-- =============================================================================
-- Gemba — KenGen Staff Task Board (Phase 2 Server-Side RPC Functions)
-- File: supabase/phase2_rpc.sql
--
-- Prerequisites:
--   • Run supabase/schema.sql first (Phase 1).
--   • All functions use parameterized PL/pgSQL queries, strict search_path,
--     and enforce role + access-window checks inside the database.
--   • PIN verification, activation/reset code redemption, and session refresh
--     are restricted to service_role (called only by the gemba-auth Edge Function).
--   • No email addresses are collected, stored, or referenced anywhere.
-- =============================================================================

create extension if not exists pgcrypto;

-- -----------------------------------------------------------------------------
-- 1. Auth & PIN Helpers (service_role ONLY — called by gemba-auth Edge Function)
-- -----------------------------------------------------------------------------

-- Checks whether a staff member has an active access period and returns their
-- profile + roles (used by token refresh to revoke removed staff immediately).
create or replace function public.get_active_staff_session(p_staff_id uuid)
returns jsonb
language plpgsql
security definer
set search_path = public, extensions
as $$
declare
  v_staff record;
  v_roles jsonb;
begin
  select s.id, s.staff_number, s.full_name, sap.start_at
    into v_staff
    from public.staff s
    join public.staff_access_periods sap
      on sap.staff_id = s.id
     and sap.status = 'active'
     and sap.end_at is null
   where s.id = p_staff_id
   limit 1;

  if v_staff.id is null then
    return jsonb_build_object('ok', false, 'error', 'INACTIVE');
  end if;

  select coalesce(jsonb_agg(ur.role order by ur.role), '[]'::jsonb)
    into v_roles
    from public.user_roles ur
   where ur.staff_id = v_staff.id;

  return jsonb_build_object(
    'ok', true,
    'staff', jsonb_build_object(
      'id', v_staff.id,
      'staff_number', v_staff.staff_number,
      'full_name', v_staff.full_name,
      'access_start_at', v_staff.start_at
    ),
    'roles', v_roles
  );
end;
$$;

-- Verifies a 4-digit PIN using bcrypt, enforces server-side 5-attempt lockout,
-- and returns the active staff session payload on success.
create or replace function public.verify_staff_pin(
  p_staff_number text,
  p_pin text
)
returns jsonb
language plpgsql
security definer
set search_path = public, extensions
as $$
declare
  v_staff record;
  v_active_start timestamptz;
  v_new_attempts integer;
  v_roles jsonb;
begin
  if p_staff_number is null or trim(p_staff_number) = '' or p_pin is null or p_pin !~ '^[0-9]{4}$' then
    return jsonb_build_object('ok', false, 'error', 'INVALID_CREDENTIALS');
  end if;

  select s.id, s.staff_number, s.full_name, s.failed_attempts, s.locked_at, s.pin_hash
    into v_staff
    from public.staff s
   where lower(s.staff_number) = lower(trim(p_staff_number))
   for update;

  if v_staff.id is null then
    return jsonb_build_object('ok', false, 'error', 'INVALID_CREDENTIALS');
  end if;

  select sap.start_at
    into v_active_start
    from public.staff_access_periods sap
   where sap.staff_id = v_staff.id
     and sap.status = 'active'
     and sap.end_at is null
   limit 1;

  if v_active_start is null then
    return jsonb_build_object('ok', false, 'error', 'INACTIVE');
  end if;

  if v_staff.locked_at is not null or v_staff.failed_attempts >= 5 then
    return jsonb_build_object(
      'ok', false,
      'error', 'LOCKED',
      'locked_at', v_staff.locked_at
    );
  end if;

  if v_staff.pin_hash is null then
    return jsonb_build_object('ok', false, 'error', 'NO_PIN_SET');
  end if;

  if crypt(p_pin, v_staff.pin_hash) <> v_staff.pin_hash then
    v_new_attempts := v_staff.failed_attempts + 1;

    update public.staff
       set failed_attempts = v_new_attempts,
           locked_at = case when v_new_attempts >= 5 then now() else null end
     where id = v_staff.id;

    if v_new_attempts >= 5 then
      return jsonb_build_object('ok', false, 'error', 'LOCKED', 'attempts_remaining', 0);
    end if;

    return jsonb_build_object(
      'ok', false,
      'error', 'INVALID_CREDENTIALS',
      'attempts_remaining', greatest(0, 5 - v_new_attempts)
    );
  end if;

  update public.staff
     set failed_attempts = 0,
         locked_at = null
   where id = v_staff.id;

  select coalesce(jsonb_agg(ur.role order by ur.role), '[]'::jsonb)
    into v_roles
    from public.user_roles ur
   where ur.staff_id = v_staff.id;

  return jsonb_build_object(
    'ok', true,
    'staff', jsonb_build_object(
      'id', v_staff.id,
      'staff_number', v_staff.staff_number,
      'full_name', v_staff.full_name,
      'access_start_at', v_active_start
    ),
    'roles', v_roles
  );
end;
$$;

-- Consumes a single-use, unexpired (30-minute) activation or reset code,
-- stores the new bcrypt-hashed 4-digit PIN, clears lockout, and returns session.
create or replace function public.activate_or_reset_pin(
  p_staff_number text,
  p_code text,
  p_new_pin text
)
returns jsonb
language plpgsql
security definer
set search_path = public, extensions
as $$
declare
  v_staff record;
  v_active_start timestamptz;
  v_code_row record;
  v_matched_id uuid;
  v_roles jsonb;
begin
  if p_staff_number is null or trim(p_staff_number) = '' then
    return jsonb_build_object('ok', false, 'error', 'INVALID_INPUT');
  end if;

  if p_code is null or trim(p_code) !~ '^[0-9]{6}$' then
    return jsonb_build_object('ok', false, 'error', 'INVALID_CODE');
  end if;

  if p_new_pin is null or p_new_pin !~ '^[0-9]{4}$' then
    return jsonb_build_object('ok', false, 'error', 'INVALID_PIN');
  end if;

  select s.id, s.staff_number, s.full_name
    into v_staff
    from public.staff s
   where lower(s.staff_number) = lower(trim(p_staff_number))
   for update;

  if v_staff.id is null then
    return jsonb_build_object('ok', false, 'error', 'INVALID_CODE');
  end if;

  select sap.start_at
    into v_active_start
    from public.staff_access_periods sap
   where sap.staff_id = v_staff.id
     and sap.status = 'active'
     and sap.end_at is null
   limit 1;

  if v_active_start is null then
    return jsonb_build_object('ok', false, 'error', 'INACTIVE');
  end if;

  for v_code_row in
    select ac.id, ac.code_hash
      from public.auth_codes ac
     where ac.staff_id = v_staff.id
       and ac.used_at is null
       and ac.expires_at > now()
     order by ac.created_at desc
     for update
  loop
    if crypt(trim(p_code), v_code_row.code_hash) = v_code_row.code_hash then
      v_matched_id := v_code_row.id;
      exit;
    end if;
  end loop;

  if v_matched_id is null then
    return jsonb_build_object('ok', false, 'error', 'INVALID_CODE');
  end if;

  -- Mark matched code and any older unused codes for this staff member as used
  update public.auth_codes
     set used_at = now()
   where staff_id = v_staff.id
     and used_at is null;

  update public.staff
     set pin_hash = crypt(p_new_pin, gen_salt('bf', 10)),
         failed_attempts = 0,
         locked_at = null
   where id = v_staff.id;

  select coalesce(jsonb_agg(ur.role order by ur.role), '[]'::jsonb)
    into v_roles
    from public.user_roles ur
   where ur.staff_id = v_staff.id;

  return jsonb_build_object(
    'ok', true,
    'staff', jsonb_build_object(
      'id', v_staff.id,
      'staff_number', v_staff.staff_number,
      'full_name', v_staff.full_name,
      'access_start_at', v_active_start
    ),
    'roles', v_roles
  );
end;
$$;

-- Strictly lock auth verification RPCs to service_role only
revoke all on function public.get_active_staff_session(uuid) from public, anon, authenticated;
revoke all on function public.verify_staff_pin(text, text) from public, anon, authenticated;
revoke all on function public.activate_or_reset_pin(text, text, text) from public, anon, authenticated;
grant execute on function public.get_active_staff_session(uuid) to service_role;
grant execute on function public.verify_staff_pin(text, text) to service_role;
grant execute on function public.activate_or_reset_pin(text, text, text) to service_role;

-- -----------------------------------------------------------------------------
-- 2. Issue Activation / Reset Code (Supervisor / Assistant Manager / Owner)
-- -----------------------------------------------------------------------------

create or replace function public.issue_auth_code(
  p_staff_number text,
  p_purpose text
)
returns jsonb
language plpgsql
security definer
set search_path = public, extensions
as $$
declare
  v_actor uuid := public.current_staff_id();
  v_target record;
  v_code text;
  v_expires timestamptz := now() + interval '30 minutes';
begin
  if v_actor is null then
    raise exception 'Authentication required.';
  end if;

  if not (public.has_role('supervisor') or public.has_role('assistant_manager') or public.has_role('owner')) then
    raise exception 'Only Supervisors or Assistant Managers can issue codes.';
  end if;

  if p_purpose not in ('activation', 'reset') then
    raise exception 'Purpose must be activation or reset.';
  end if;

  select s.id, s.staff_number, s.full_name
    into v_target
    from public.staff s
    join public.staff_access_periods sap
      on sap.staff_id = s.id
     and sap.status = 'active'
     and sap.end_at is null
   where lower(s.staff_number) = lower(trim(p_staff_number))
   limit 1;

  if v_target.id is null then
    raise exception 'No active staff member found with that staff number.';
  end if;

  -- Invalidate any earlier unused codes of the same purpose
  update public.auth_codes
     set used_at = now()
   where staff_id = v_target.id
     and purpose = p_purpose
     and used_at is null;

  -- Generate cryptographically random 6-digit code
  v_code := lpad(
    (abs(('x' || encode(gen_random_bytes(8), 'hex'))::bit(63)::bigint) % 1000000)::text,
    6,
    '0'
  );

  insert into public.auth_codes (staff_id, purpose, code_hash, issued_by, expires_at)
  values (
    v_target.id,
    p_purpose,
    crypt(v_code, gen_salt('bf', 10)),
    v_actor,
    v_expires
  );

  return jsonb_build_object(
    'ok', true,
    'staff_number', v_target.staff_number,
    'full_name', v_target.full_name,
    'purpose', p_purpose,
    'code', v_code,
    'expires_at', v_expires
  );
end;
$$;

revoke all on function public.issue_auth_code(text, text) from public, anon;
grant execute on function public.issue_auth_code(text, text) to authenticated;

-- -----------------------------------------------------------------------------
-- 3. Staff & Role Management RPCs
-- -----------------------------------------------------------------------------

create or replace function public.propose_staff(
  p_staff_number text,
  p_full_name text
)
returns uuid
language plpgsql
security definer
set search_path = public, extensions
as $$
declare
  v_actor uuid := public.current_staff_id();
  v_staff_id uuid;
  v_period_id uuid;
begin
  if v_actor is null then
    raise exception 'Authentication required.';
  end if;

  select id into v_staff_id
    from public.staff
   where lower(staff_number) = lower(trim(p_staff_number));

  if v_staff_id is not null then
    if exists (
      select 1 from public.staff_access_periods
       where staff_id = v_staff_id and status in ('active', 'pending')
    ) then
      raise exception 'This staff member is already active or pending review.';
    end if;
  else
    insert into public.staff (staff_number, full_name, pin_hash)
    values (trim(p_staff_number), trim(p_full_name), null)
    returning id into v_staff_id;
  end if;

  insert into public.staff_access_periods (staff_id, status, proposed_by)
  values (v_staff_id, 'pending', v_actor)
  returning id into v_period_id;

  insert into public.alerts (recipient_id, alert_type, message)
  select ur.staff_id, 'staff_proposal',
         'New staff proposal for ' || trim(p_full_name) || ' (' || trim(p_staff_number) || ') awaits review.'
    from public.user_roles ur
    join public.staff_access_periods sap
      on sap.staff_id = ur.staff_id and sap.status = 'active' and sap.end_at is null
   where ur.role = 'supervisor';

  return v_period_id;
end;
$$;

create or replace function public.add_staff_direct(
  p_staff_number text,
  p_full_name text
)
returns uuid
language plpgsql
security definer
set search_path = public, extensions
as $$
declare
  v_actor uuid := public.current_staff_id();
  v_staff_id uuid;
begin
  if v_actor is null or not (public.has_role('supervisor') or public.has_role('assistant_manager') or public.has_role('owner')) then
    raise exception 'Only Supervisors or Assistant Managers can add staff directly.';
  end if;

  select id into v_staff_id
    from public.staff
   where lower(staff_number) = lower(trim(p_staff_number));

  if v_staff_id is not null then
    if exists (
      select 1 from public.staff_access_periods
       where staff_id = v_staff_id and status = 'active' and end_at is null
    ) then
      raise exception 'Staff member is already active.';
    end if;
  else
    insert into public.staff (staff_number, full_name, pin_hash)
    values (trim(p_staff_number), trim(p_full_name), null)
    returning id into v_staff_id;
  end if;

  insert into public.staff_access_periods (staff_id, status, proposed_by, approved_by, start_at)
  values (v_staff_id, 'active', v_actor, v_actor, now());

  insert into public.user_roles (staff_id, role)
  values (v_staff_id, 'staff')
  on conflict (staff_id, role) do nothing;

  return v_staff_id;
end;
$$;

create or replace function public.review_staff_proposal(
  p_period_id uuid,
  p_approve boolean
)
returns void
language plpgsql
security definer
set search_path = public, extensions
as $$
declare
  v_actor uuid := public.current_staff_id();
  v_period record;
begin
  if v_actor is null or not public.has_role('supervisor') then
    raise exception 'Only Supervisors can approve or decline staff proposals.';
  end if;

  select * into v_period
    from public.staff_access_periods
   where id = p_period_id
   for update;

  if v_period.id is null or v_period.status <> 'pending' then
    raise exception 'Proposal is no longer pending.';
  end if;

  if p_approve then
    update public.staff_access_periods
       set status = 'active',
           approved_by = v_actor,
           start_at = now(),
           end_at = null
     where id = p_period_id;

    insert into public.user_roles (staff_id, role)
    values (v_period.staff_id, 'staff')
    on conflict (staff_id, role) do nothing;
  else
    update public.staff_access_periods
       set status = 'declined',
           approved_by = v_actor,
           end_at = now()
     where id = p_period_id;
  end if;
end;
$$;

create or replace function public.remove_staff(p_staff_id uuid)
returns void
language plpgsql
security definer
set search_path = public, extensions
as $$
declare
  v_actor uuid := public.current_staff_id();
begin
  if v_actor is null or not (public.has_role('supervisor') or public.has_role('assistant_manager') or public.has_role('owner')) then
    raise exception 'Only Supervisors or Assistant Managers can remove staff.';
  end if;

  if exists (select 1 from public.user_roles where staff_id = p_staff_id and role = 'owner') then
    raise exception 'The Owner account cannot be removed.';
  end if;

  update public.staff_access_periods
     set status = 'removed',
         end_at = now()
   where staff_id = p_staff_id
     and status = 'active'
     and end_at is null;

  if not found then
    raise exception 'No active access period found for this staff member.';
  end if;

  -- Invalidate unused codes on removal
  update public.auth_codes
     set used_at = now()
   where staff_id = p_staff_id
     and used_at is null;
end;
$$;

create or replace function public.set_staff_role(
  p_staff_id uuid,
  p_role text,
  p_enabled boolean
)
returns void
language plpgsql
security definer
set search_path = public, extensions
as $$
declare
  v_actor uuid := public.current_staff_id();
begin
  if v_actor is null or not public.has_role('assistant_manager') then
    raise exception 'Only Assistant Managers can manage Supervisor and Assistant Manager roles.';
  end if;

  if p_role not in ('supervisor', 'assistant_manager') then
    raise exception 'Only supervisor and assistant_manager roles can be changed here.';
  end if;

  if p_enabled then
    insert into public.user_roles (staff_id, role)
    values (p_staff_id, p_role)
    on conflict (staff_id, role) do nothing;
  else
    if p_role = 'assistant_manager' and exists (
      select 1 from public.user_roles where staff_id = p_staff_id and role = 'owner'
    ) then
      raise exception 'The Owner Assistant Manager role cannot be removed.';
    end if;

    delete from public.user_roles
     where staff_id = p_staff_id
       and role = p_role;
  end if;
end;
$$;

-- -----------------------------------------------------------------------------
-- 4. Atomic Task Workflow RPCs
-- -----------------------------------------------------------------------------

create or replace function public.pick_up_task(p_task_id uuid)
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

  select * into v_task from public.tasks where id = p_task_id for update;
  if v_task.status = 'suspended' then
    raise exception 'Suspended tasks cannot be picked up. Only a Supervisor can modify the task back to Open.';
  end if;
  if v_task.status in ('resolved') then
    raise exception 'Resolved tasks cannot be picked up.';
  end if;

  insert into public.task_workers (task_id, staff_id)
  values (p_task_id, v_actor)
  on conflict (task_id, staff_id) do nothing;

  if v_task.status = 'open' then
    update public.tasks set status = 'in_progress' where id = p_task_id;
  end if;

  insert into public.task_history (task_id, actor_id, event_type, details)
  values (p_task_id, v_actor, 'worker_picked_up', jsonb_build_object('staff_id', v_actor));
end;
$$;

create or replace function public.assign_task(
  p_task_id uuid,
  p_staff_id uuid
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
  if v_actor is null or not (public.has_role('supervisor') or public.has_role('assistant_manager')) then
    raise exception 'Only Supervisors or Assistant Managers can assign tasks.';
  end if;
  if not public.can_see_task(p_task_id) then
    raise exception 'Task not accessible.';
  end if;
  if not exists (
    select 1 from public.staff_access_periods
     where staff_id = p_staff_id and status = 'active' and end_at is null
  ) then
    raise exception 'Assignee must be an active staff member.';
  end if;

  select * into v_task from public.tasks where id = p_task_id for update;

  update public.task_assignments
     set active = false
   where task_id = p_task_id and active = true;

  insert into public.task_assignments (task_id, staff_id, assigned_by, active)
  values (p_task_id, p_staff_id, v_actor, true);

  if v_task.status = 'open' then
    update public.tasks set status = 'in_progress' where id = p_task_id;
  end if;

  insert into public.task_history (task_id, actor_id, event_type, details)
  values (p_task_id, v_actor, 'task_assigned', jsonb_build_object('assignee_id', p_staff_id));

  insert into public.alerts (recipient_id, task_id, alert_type, message)
  values (p_staff_id, p_task_id, 'task_assigned', 'You were assigned to: ' || v_task.title);
end;
$$;

create or replace function public.modify_task(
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
  if v_actor is null or not (public.has_role('supervisor') or public.has_role('assistant_manager')) then
    raise exception 'Only Supervisors or Assistant Managers can modify tasks.';
  end if;
  if not public.can_see_task(p_task_id) then
    raise exception 'Task not accessible.';
  end if;
  if trim(coalesce(p_title, '')) = '' or p_due_date is null then
    raise exception 'Title and due date are required.';
  end if;

  select * into v_task from public.tasks where id = p_task_id for update;
  if v_task.status = 'resolved' then
    raise exception 'Resolved tasks cannot be modified.';
  end if;
  if v_task.status = 'suspended' and not public.has_role('supervisor') then
    raise exception 'Only Supervisors can modify a suspended task back to Open.';
  end if;

  delete from public.task_workers where task_id = p_task_id;

  update public.tasks
     set title = trim(p_title),
         due_date = p_due_date,
         status = 'open'
   where id = p_task_id;
end;
$$;

create or replace function public.suspend_task(
  p_task_id uuid,
  p_reason text default null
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

  select * into v_task from public.tasks where id = p_task_id for update;
  if v_task.status in ('accepted', 'resolved') then
    raise exception 'Accepted or resolved tasks cannot be suspended.';
  end if;

  update public.tasks set status = 'suspended' where id = p_task_id;

  if trim(coalesce(p_reason, '')) <> '' then
    insert into public.task_comments (task_id, author_id, body)
    values (p_task_id, v_actor, 'Suspended: ' || trim(p_reason));
  end if;
end;
$$;

create or replace function public.resume_task(p_task_id uuid)
returns void
language plpgsql
security definer
set search_path = public, extensions
as $$
declare
  v_actor uuid := public.current_staff_id();
  v_task record;
begin
  if v_actor is null or not public.has_role('supervisor') then
    raise exception 'Only Supervisors can modify a suspended task back to Open.';
  end if;
  if not public.can_see_task(p_task_id) then
    raise exception 'Task not accessible.';
  end if;

  select * into v_task from public.tasks where id = p_task_id for update;
  if v_task.status <> 'suspended' then
    raise exception 'Only suspended tasks can be resumed.';
  end if;

  delete from public.task_workers where task_id = p_task_id;
  update public.tasks set status = 'open' where id = p_task_id;
end;
$$;

create or replace function public.mark_task_complete(
  p_task_id uuid,
  p_work_order_number text
)
returns uuid
language plpgsql
security definer
set search_path = public, extensions
as $$
declare
  v_actor uuid := public.current_staff_id();
  v_task record;
  v_completion_id uuid;
begin
  if v_actor is null or not public.can_see_task(p_task_id) then
    raise exception 'Task not accessible.';
  end if;

  if trim(coalesce(p_work_order_number, '')) = '' then
    raise exception 'Work order number is required to mark a task complete.';
  end if;

  select * into v_task from public.tasks where id = p_task_id for update;
  if v_task.status = 'suspended' then
    raise exception 'Suspended tasks cannot be marked complete. Only a Supervisor can modify the task back to Open.';
  end if;
  if v_task.status in ('accepted', 'resolved') then
    raise exception 'Task is already accepted or resolved.';
  end if;

  insert into public.task_completions (task_id, work_order_number, completed_by)
  values (p_task_id, trim(p_work_order_number), v_actor)
  returning id into v_completion_id;

  update public.tasks set status = 'marked_complete' where id = p_task_id;

  insert into public.alerts (recipient_id, task_id, alert_type, message)
  select ur.staff_id, p_task_id, 'ready_for_accept',
         'Task marked complete (WO ' || trim(p_work_order_number) || '): ' || v_task.title
    from public.user_roles ur
    join public.staff_access_periods sap
      on sap.staff_id = ur.staff_id and sap.status = 'active' and sap.end_at is null
   where ur.role = 'supervisor';

  return v_completion_id;
end;
$$;

create or replace function public.accept_task(p_task_id uuid)
returns void
language plpgsql
security definer
set search_path = public, extensions
as $$
declare
  v_actor uuid := public.current_staff_id();
  v_task record;
begin
  if v_actor is null or not public.has_role('supervisor') then
    raise exception 'Only Supervisors can accept completed tasks.';
  end if;
  if not public.can_see_task(p_task_id) then
    raise exception 'Task not accessible.';
  end if;

  select * into v_task from public.tasks where id = p_task_id for update;
  if v_task.status <> 'marked_complete' then
    raise exception 'Task must be marked complete before it can be accepted.';
  end if;

  update public.tasks set status = 'accepted' where id = p_task_id;

  insert into public.alerts (recipient_id, task_id, alert_type, message)
  select ur.staff_id, p_task_id, 'ready_for_resolve',
         'Task accepted and ready to resolve: ' || v_task.title
    from public.user_roles ur
    join public.staff_access_periods sap
      on sap.staff_id = ur.staff_id and sap.status = 'active' and sap.end_at is null
   where ur.role = 'assistant_manager';
end;
$$;

create or replace function public.resolve_task(p_task_id uuid)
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
    raise exception 'Only Assistant Managers can resolve accepted tasks.';
  end if;
  if not public.can_see_task(p_task_id) then
    raise exception 'Task not accessible.';
  end if;

  select * into v_task from public.tasks where id = p_task_id for update;
  if v_task.status <> 'accepted' then
    raise exception 'Task must be accepted by a Supervisor before it can be resolved.';
  end if;

  update public.tasks set status = 'resolved' where id = p_task_id;

  insert into public.alerts (recipient_id, task_id, alert_type, message)
  select distinct w.staff_id, p_task_id, 'task_resolved',
         'Task resolved: ' || v_task.title
    from public.task_workers w
   where w.task_id = p_task_id;
end;
$$;

create or replace function public.void_task_completion(
  p_task_id uuid,
  p_completion_id uuid,
  p_reason text default null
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
  if v_actor is null or not (public.has_role('supervisor') or public.has_role('assistant_manager')) then
    raise exception 'Only Supervisors or Assistant Managers can void a completion.';
  end if;
  if not public.can_see_task(p_task_id) then
    raise exception 'Task not accessible.';
  end if;

  select * into v_task from public.tasks where id = p_task_id for update;
  if v_task.status = 'resolved' then
    raise exception 'Resolved tasks cannot have completions voided.';
  end if;

  update public.task_completions
     set voided_at = now()
   where id = p_completion_id
     and task_id = p_task_id
     and voided_at is null;

  if not found then
    raise exception 'Completion record not found or already voided.';
  end if;

  update public.tasks set status = 'in_progress' where id = p_task_id;

  insert into public.task_history (task_id, actor_id, event_type, details)
  values (
    p_task_id,
    v_actor,
    'completion_voided',
    jsonb_build_object('completion_id', p_completion_id, 'reason', nullif(trim(coalesce(p_reason, '')), ''))
  );
end;
$$;

-- -----------------------------------------------------------------------------
-- 5. Alerts & Export Log RPCs
-- -----------------------------------------------------------------------------

create or replace function public.mark_alert_read(p_alert_id uuid)
returns void
language plpgsql
security definer
set search_path = public, extensions
as $$
declare
  v_actor uuid := public.current_staff_id();
begin
  if v_actor is null then
    raise exception 'Authentication required.';
  end if;

  update public.alerts
     set read_at = now()
   where id = p_alert_id
     and recipient_id = v_actor
     and read_at is null;
end;
$$;

create or replace function public.mark_all_alerts_read()
returns void
language plpgsql
security definer
set search_path = public, extensions
as $$
declare
  v_actor uuid := public.current_staff_id();
begin
  if v_actor is null then
    raise exception 'Authentication required.';
  end if;

  update public.alerts
     set read_at = now()
   where recipient_id = v_actor
     and read_at is null;
end;
$$;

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

-- Grant execute strictly to authenticated role (not anon)
revoke all on function public.propose_staff(text, text) from public, anon;
revoke all on function public.add_staff_direct(text, text) from public, anon;
revoke all on function public.review_staff_proposal(uuid, boolean) from public, anon;
revoke all on function public.remove_staff(uuid) from public, anon;
revoke all on function public.set_staff_role(uuid, text, boolean) from public, anon;
revoke all on function public.pick_up_task(uuid) from public, anon;
revoke all on function public.assign_task(uuid, uuid) from public, anon;
revoke all on function public.modify_task(uuid, text, date) from public, anon;
revoke all on function public.suspend_task(uuid, text) from public, anon;
revoke all on function public.resume_task(uuid) from public, anon;
revoke all on function public.mark_task_complete(uuid, text) from public, anon;
revoke all on function public.accept_task(uuid) from public, anon;
revoke all on function public.resolve_task(uuid) from public, anon;
revoke all on function public.void_task_completion(uuid, uuid, text) from public, anon;
revoke all on function public.mark_alert_read(uuid) from public, anon;
revoke all on function public.mark_all_alerts_read() from public, anon;
revoke all on function public.log_export(jsonb) from public, anon;

grant execute on function public.propose_staff(text, text) to authenticated;
grant execute on function public.add_staff_direct(text, text) to authenticated;
grant execute on function public.review_staff_proposal(uuid, boolean) to authenticated;
grant execute on function public.remove_staff(uuid) to authenticated;
grant execute on function public.set_staff_role(uuid, text, boolean) to authenticated;
grant execute on function public.pick_up_task(uuid) to authenticated;
grant execute on function public.assign_task(uuid, uuid) to authenticated;
grant execute on function public.modify_task(uuid, text, date) to authenticated;
grant execute on function public.suspend_task(uuid, text) to authenticated;
grant execute on function public.resume_task(uuid) to authenticated;
grant execute on function public.mark_task_complete(uuid, text) to authenticated;
grant execute on function public.accept_task(uuid) to authenticated;
grant execute on function public.resolve_task(uuid) to authenticated;
grant execute on function public.void_task_completion(uuid, uuid, text) to authenticated;
grant execute on function public.mark_alert_read(uuid) to authenticated;
grant execute on function public.mark_all_alerts_read() to authenticated;
grant execute on function public.log_export(jsonb) to authenticated;
