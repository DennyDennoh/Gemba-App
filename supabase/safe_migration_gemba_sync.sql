-- =============================================================================
-- Gemba — Safe Incremental Migration (DO NOT rerun schema.sql on live DB)
-- File: supabase/safe_migration_gemba_sync.sql
--
-- Purpose:
--   Idempotent, purely additive updates to bring an already-running Gemba
--   Supabase database in sync with the latest Android & Web clients without
--   dropping tables, deleting data, or touching existing rows.
--
-- Before running:
--   1. Review each section below in the Supabase SQL Editor.
--   2. Back up or verify your project snapshot if unsure.
--   3. If you still have the old unused hardcoded '123456' activation code row
--      for Kgn71590, run section 1 to expire it immediately.
-- =============================================================================

-- -----------------------------------------------------------------------------
-- 1. Expire any leftover unredeemed activation codes on the Owner account
--    (Safe no-op if Kgn71590 already activated or already has a fresh code.)
-- -----------------------------------------------------------------------------
-- Uncomment ONLY if you suspect an old hardcoded '123456' code is still active:
-- update public.auth_codes
--    set used_at = now()
--  where staff_id = (select id from public.staff where lower(staff_number) = lower('Kgn71590'))
--    and purpose = 'activation'
--    and used_at is null;

-- -----------------------------------------------------------------------------
-- 2. Export log: allow every signed-in staff member to log & view ONLY their own
--    exports (matches the profile-isolated Saved Exports screen).
-- -----------------------------------------------------------------------------
drop policy if exists "export_log_select_privileged" on public.export_log;
drop policy if exists "export_log_select_own" on public.export_log;
create policy "export_log_select_own" on public.export_log
  for select using (exporter_id = public.current_staff_id());

create or replace function public.log_export(p_filters jsonb default '{}'::jsonb)
returns uuid
language plpgsql
security definer
set search_path = public, extensions
as $$
declare
  v_actor uuid := public.current_staff_id();
  v_log_id uuid;
begin
  if v_actor is null then
    raise exception 'Sign in to export your work history.';
  end if;

  insert into public.export_log (exporter_id, filters)
  values (v_actor, coalesce(p_filters, '{}'::jsonb))
  returning id into v_log_id;

  return v_log_id;
end;
$$;

revoke all on function public.log_export(jsonb) from public, anon;
grant execute on function public.log_export(jsonb) to authenticated;

-- -----------------------------------------------------------------------------
-- 3. Allow video attachments (mp4, webm, mov, 3gp) alongside photos & PDFs
--    in the private `task-files` bucket and `task_attachments` check constraint.
-- -----------------------------------------------------------------------------
update storage.buckets
   set public = false,
       file_size_limit = 10485760,
       allowed_mime_types = array[
         'image/jpeg', 'image/png', 'image/webp', 'image/gif',
         'video/mp4', 'video/webm', 'video/quicktime', 'video/3gpp',
         'application/pdf'
       ]
 where id = 'task-files';

do $$
declare
  v_constraint text;
begin
  select c.conname into v_constraint
    from pg_constraint c
    join pg_class t on t.oid = c.conrelid
    join pg_namespace n on n.oid = t.relnamespace
   where n.nspname = 'public'
     and t.relname = 'task_attachments'
     and c.contype = 'c'
     and pg_get_constraintdef(c.oid) ilike '%mime_type%';

  if v_constraint is not null then
    execute format('alter table public.task_attachments drop constraint %I', v_constraint);
  end if;

  alter table public.task_attachments
    add constraint task_attachments_mime_type_check
    check (
      mime_type like 'image/%'
      or mime_type like 'video/%'
      or mime_type = 'application/pdf'
    );
end;
$$;

-- -----------------------------------------------------------------------------
-- 4. Optional new RPCs used by Android Task Detail (Edit header & Reopen task)
--    Purely additive; safe to run on the live database.
-- -----------------------------------------------------------------------------
create or replace function public.edit_task_header(
  p_task_id uuid,
  p_title text,
  p_due_date date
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
  if v_task.status = 'resolved' then
    raise exception 'Resolved tasks are read-only.';
  end if;
  if not (
    v_task.created_by = v_actor
    or public.has_role('supervisor')
    or public.has_role('owner')
  ) then
    raise exception 'Only the task creator or a Supervisor can edit the title or due date.';
  end if;

  update public.tasks
     set title = trim(p_title),
         due_date = p_due_date
   where id = p_task_id;
end;
$$;

create or replace function public.reopen_task(p_task_id uuid)
returns void
language plpgsql
security definer
set search_path = public, extensions
as $$
declare
  v_actor uuid := public.current_staff_id();
  v_task record;
begin
  if v_actor is null or not (public.has_role('assistant_manager') or public.has_role('owner')) then
    raise exception 'Only Assistant Managers can reopen resolved tasks.';
  end if;
  if not public.can_see_task(p_task_id) then
    raise exception 'Task not accessible.';
  end if;

  select * into v_task from public.tasks where id = p_task_id for update;
  if v_task.status <> 'resolved' then
    raise exception 'Only resolved tasks can be reopened.';
  end if;

  update public.tasks
     set status = 'open'
   where id = p_task_id;

  insert into public.task_history (task_id, actor_id, event_type, details)
  values (p_task_id, v_actor, 'task_reopened', jsonb_build_object('previous_status', 'resolved'));
end;
$$;

revoke all on function public.edit_task_header(uuid, text, date) from public, anon;
revoke all on function public.reopen_task(uuid) from public, anon;
grant execute on function public.edit_task_header(uuid, text, date) to authenticated;
grant execute on function public.reopen_task(uuid) to authenticated;
