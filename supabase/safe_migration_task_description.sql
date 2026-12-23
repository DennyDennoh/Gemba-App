-- =============================================================================
-- Gemba — Safe Incremental Migration: Task Description Support
-- File: supabase/safe_migration_task_description.sql
--
-- Purpose:
--   Idempotent, purely additive migration that wires up `public.tasks.description`:
--     1. Ensures `public.tasks.description` exists (safe no-op if already present).
--     2. Replaces `public.edit_task_header` with a 4-argument version accepting
--        optional `p_description` (default NULL) while enforcing the exact same
--        server-side authorization as editing the title (task creator, Supervisor,
--        or Owner on non-resolved tasks).
--     3. Updates `public.log_task_history()` so task creation includes
--        `description` and updates record `description_changed`.
--
--   Safe to run on the live database: does NOT drop tables, delete rows, or
--   alter existing data. Do NOT rerun schema.sql.
-- =============================================================================

begin;

-- 1. Ensure the optional description column exists (no-op if already present).
alter table public.tasks
  add column if not exists description text;

-- 2. Replace 3-arg edit_task_header with 4-arg version to avoid PostgREST
--    overload ambiguity. Older 3-arg callers pass p_description = NULL, which
--    preserves the existing description. New callers send '' to explicitly clear
--    it or non-empty text to trim & save it.
drop function if exists public.edit_task_header(uuid, text, date);

create or replace function public.edit_task_header(
  p_task_id uuid,
  p_title text,
  p_due_date date,
  p_description text default null
)
returns void
language plpgsql
security definer
set search_path = public, extensions
as $$
declare
  v_actor uuid := public.current_staff_id();
  v_task record;
begin
  if v_actor is null or not public.can_see_task(p_task_id) then
    raise exception 'Task not accessible.';
  end if;
  if trim(coalesce(p_title, '')) = '' or p_due_date is null then
    raise exception 'Title and due date are required.';
  end if;

  select * into v_task from public.tasks where id = p_task_id for update;
  if not found then
    raise exception 'Task not found.';
  end if;
  if v_task.status = 'resolved' then
    raise exception 'Resolved tasks are read-only.';
  end if;
  if not (
    v_task.created_by = v_actor
    or public.has_role('supervisor')
    or public.has_role('owner')
  ) then
    raise exception 'Only the task creator or a Supervisor can edit the task details.';
  end if;

  update public.tasks
     set title = trim(p_title),
         due_date = p_due_date,
         description = case
           when p_description is null then description
           else nullif(trim(p_description), '')
         end
   where id = p_task_id;
end;
$$;

revoke all on function public.edit_task_header(uuid, text, date, text) from public, anon;
grant execute on function public.edit_task_header(uuid, text, date, text) to authenticated;

-- 3. Update task history trigger function to record description on creation
--    and log `description_changed` on updates (trigger itself stays intact).
create or replace function public.log_task_history()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
declare
  v_actor uuid := coalesce(public.current_staff_id(), new.created_by);
begin
  if tg_op = 'INSERT' then
    insert into public.task_history (task_id, actor_id, event_type, details)
    values (
      new.id,
      v_actor,
      'task_created',
      jsonb_build_object(
        'old', null,
        'new', jsonb_build_object(
          'title', new.title,
          'description', new.description,
          'due_date', new.due_date,
          'status', new.status
        )
      )
    );
    return new;
  end if;

  if tg_op = 'UPDATE' then
    if old.status is distinct from new.status then
      insert into public.task_history (task_id, actor_id, event_type, details)
      values (
        new.id,
        v_actor,
        'status_changed',
        jsonb_build_object(
          'old', jsonb_build_object('status', old.status),
          'new', jsonb_build_object('status', new.status)
        )
      );
    end if;

    if old.due_date is distinct from new.due_date then
      insert into public.task_history (task_id, actor_id, event_type, details)
      values (
        new.id,
        v_actor,
        'due_date_changed',
        jsonb_build_object(
          'old', jsonb_build_object('due_date', old.due_date),
          'new', jsonb_build_object('due_date', new.due_date)
        )
      );
    end if;

    if old.title is distinct from new.title then
      insert into public.task_history (task_id, actor_id, event_type, details)
      values (
        new.id,
        v_actor,
        'title_changed',
        jsonb_build_object(
          'old', jsonb_build_object('title', old.title),
          'new', jsonb_build_object('title', new.title)
        )
      );
    end if;

    if old.description is distinct from new.description then
      insert into public.task_history (task_id, actor_id, event_type, details)
      values (
        new.id,
        v_actor,
        'description_changed',
        jsonb_build_object(
          'old', jsonb_build_object('description', old.description),
          'new', jsonb_build_object('description', new.description)
        )
      );
    end if;

    return new;
  end if;

  return new;
end;
$$;

commit;

-- Notify PostgREST to reload the schema cache so the updated RPC signature is live immediately.
notify pgrst, 'reload schema';
