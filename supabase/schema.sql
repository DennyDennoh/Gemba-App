-- =============================================================================
-- Gemba — KenGen Staff Task Board (Phase 1 Migration)
-- File: supabase/schema.sql
--
-- Notes:
--   • Run directly in the Supabase SQL Editor.
--   • No email addresses are collected, stored, or referenced anywhere.
--   • All tables use uuid primary keys, snake_case columns, and created_at.
--   • All 13 tables enforce strict Row Level Security (RLS).
--   • Credential fields (pin_hash, failed_attempts, locked_at) and auth_codes
--     are strictly hidden from client roles.
-- =============================================================================

create extension if not exists pgcrypto;

-- -----------------------------------------------------------------------------
-- 1. Tables
-- -----------------------------------------------------------------------------

create table if not exists public.staff (
  id uuid primary key default gen_random_uuid(),
  staff_number text not null unique
    check (staff_number ~ '^(?=.*[A-Za-z])(?=.*[0-9])[A-Za-z0-9]{3,32}$'),
  full_name text not null check (char_length(trim(full_name)) >= 2),
  failed_attempts integer not null default 0 check (failed_attempts >= 0),
  locked_at timestamptz,
  pin_hash text,
  created_at timestamptz not null default now()
);

create table if not exists public.staff_access_periods (
  id uuid primary key default gen_random_uuid(),
  staff_id uuid not null references public.staff(id) on delete restrict,
  status text not null check (status in ('pending', 'active', 'declined', 'removed')),
  proposed_by uuid not null references public.staff(id) on delete restrict,
  approved_by uuid references public.staff(id) on delete restrict,
  start_at timestamptz not null default now(),
  end_at timestamptz,
  created_at timestamptz not null default now(),
  check (end_at is null or end_at >= start_at)
);

-- At most ONE active access period per staff member at a time
create unique index if not exists idx_staff_one_active_period
  on public.staff_access_periods (staff_id)
  where status = 'active';

create table if not exists public.user_roles (
  id uuid primary key default gen_random_uuid(),
  staff_id uuid not null references public.staff(id) on delete restrict,
  role text not null check (role in ('staff', 'supervisor', 'assistant_manager', 'owner')),
  created_at timestamptz not null default now(),
  unique (staff_id, role)
);

create table if not exists public.tasks (
  id uuid primary key default gen_random_uuid(),
  title text not null check (char_length(trim(title)) >= 1),
  due_date date not null,
  status text not null default 'open' check (
    status in (
      'open',
      'in_progress',
      'marked_complete',
      'accepted',
      'resolved',
      'suspended',
      'modified'
    )
  ),
  created_by uuid not null references public.staff(id) on delete restrict,
  created_at timestamptz not null default now()
);

create table if not exists public.task_assignments (
  id uuid primary key default gen_random_uuid(),
  task_id uuid not null references public.tasks(id) on delete restrict,
  staff_id uuid not null references public.staff(id) on delete restrict,
  assigned_by uuid not null references public.staff(id) on delete restrict,
  assigned_at timestamptz not null default now(),
  active boolean not null default true,
  created_at timestamptz not null default now()
);

create table if not exists public.task_workers (
  id uuid primary key default gen_random_uuid(),
  task_id uuid not null references public.tasks(id) on delete restrict,
  staff_id uuid not null references public.staff(id) on delete restrict,
  picked_at timestamptz not null default now(),
  created_at timestamptz not null default now(),
  unique (task_id, staff_id)
);

create table if not exists public.task_completions (
  id uuid primary key default gen_random_uuid(),
  task_id uuid not null references public.tasks(id) on delete restrict,
  work_order_number text not null check (char_length(trim(work_order_number)) >= 1),
  completed_by uuid not null references public.staff(id) on delete restrict,
  completed_at timestamptz not null default now(),
  voided_at timestamptz,
  created_at timestamptz not null default now()
);

create table if not exists public.task_comments (
  id uuid primary key default gen_random_uuid(),
  task_id uuid not null references public.tasks(id) on delete restrict,
  author_id uuid not null references public.staff(id) on delete restrict,
  body text not null check (char_length(trim(body)) >= 1),
  created_at timestamptz not null default now()
);

create table if not exists public.task_attachments (
  id uuid primary key default gen_random_uuid(),
  task_id uuid not null references public.tasks(id) on delete restrict,
  comment_id uuid references public.task_comments(id) on delete restrict,
  uploaded_by uuid not null references public.staff(id) on delete restrict,
  storage_path text not null unique,
  file_name text not null check (char_length(trim(file_name)) >= 1),
  mime_type text not null check (mime_type like 'image/%' or mime_type like 'video/%' or mime_type = 'application/pdf'),
  size_bytes bigint not null check (size_bytes > 0 and size_bytes <= 10485760),
  created_at timestamptz not null default now()
);

create table if not exists public.task_history (
  id uuid primary key default gen_random_uuid(),
  task_id uuid not null references public.tasks(id) on delete restrict,
  actor_id uuid references public.staff(id) on delete restrict,
  event_type text not null,
  details jsonb not null default '{}'::jsonb,
  created_at timestamptz not null default now()
);

create table if not exists public.alerts (
  id uuid primary key default gen_random_uuid(),
  recipient_id uuid not null references public.staff(id) on delete restrict,
  task_id uuid references public.tasks(id) on delete restrict,
  alert_type text not null,
  message text not null check (char_length(trim(message)) >= 1),
  read_at timestamptz,
  created_at timestamptz not null default now()
);

create table if not exists public.auth_codes (
  id uuid primary key default gen_random_uuid(),
  staff_id uuid not null references public.staff(id) on delete restrict,
  purpose text not null check (purpose in ('activation', 'reset')),
  code_hash text not null,
  issued_by uuid not null references public.staff(id) on delete restrict,
  expires_at timestamptz not null,
  used_at timestamptz,
  created_at timestamptz not null default now()
);

create table if not exists public.export_log (
  id uuid primary key default gen_random_uuid(),
  exporter_id uuid not null references public.staff(id) on delete restrict,
  filters jsonb not null default '{}'::jsonb,
  created_at timestamptz not null default now()
);

-- -----------------------------------------------------------------------------
-- 2. Indexes
-- -----------------------------------------------------------------------------
create index if not exists idx_access_periods_staff on public.staff_access_periods (staff_id, status);
create index if not exists idx_user_roles_staff on public.user_roles (staff_id);
create index if not exists idx_tasks_created_at on public.tasks (created_at desc);
create index if not exists idx_tasks_status on public.tasks (status);
create index if not exists idx_tasks_due_date on public.tasks (due_date);
create index if not exists idx_task_assignments_task on public.task_assignments (task_id) where active = true;
create index if not exists idx_task_workers_task on public.task_workers (task_id);
create index if not exists idx_task_completions_task on public.task_completions (task_id, completed_at desc);
create index if not exists idx_task_comments_task on public.task_comments (task_id, created_at asc);
create index if not exists idx_task_attachments_task on public.task_attachments (task_id);
create index if not exists idx_task_history_task on public.task_history (task_id, created_at desc);
create index if not exists idx_alerts_recipient on public.alerts (recipient_id, created_at desc);
create index if not exists idx_auth_codes_staff on public.auth_codes (staff_id, purpose) where used_at is null;
create index if not exists idx_export_log_created on public.export_log (created_at desc);

-- Safe public-schema view excluding sensitive credential columns
create or replace view public.staff_directory
with (security_invoker = true) as
  select id, staff_number, full_name, created_at
  from public.staff;

-- -----------------------------------------------------------------------------
-- 3. Security Helper Functions
-- -----------------------------------------------------------------------------

-- Resolves the currently signed-in staff UUID from the verified JWT `staff_id`
-- claim (Phase 2 RPC/Auth issues scoped tokens with `staff_id` — no email used).
-- Returns NULL when unauthenticated or when the person has NO active period.
create or replace function public.current_staff_id()
returns uuid
language sql
stable
security definer
set search_path = public
as $$
  select sap.staff_id
  from public.staff_access_periods sap
  where sap.staff_id = nullif(current_setting('request.jwt.claims', true)::jsonb ->> 'staff_id', '')::uuid
    and sap.status = 'active'
    and sap.end_at is null
  limit 1;
$$;

-- Checks whether the active signed-in staff member holds the given role.
create or replace function public.has_role(p_role text)
returns boolean
language sql
stable
security definer
set search_path = public
as $$
  select exists (
    select 1
    from public.user_roles ur
    where ur.staff_id = public.current_staff_id()
      and ur.role = p_role
  );
$$;

-- Enforces the access window:
--   1. Caller must have an active access period (removed/pending/declined => false)
--   2. task.created_at >= active_period.start_at (re-added => old tasks hidden)
create or replace function public.can_see_task(p_task_id uuid)
returns boolean
language sql
stable
security definer
set search_path = public
as $$
  select exists (
    select 1
    from public.tasks t
    join public.staff_access_periods sap
      on sap.staff_id = public.current_staff_id()
     and sap.status = 'active'
     and sap.end_at is null
    where t.id = p_task_id
      and t.created_at >= sap.start_at
  );
$$;

-- Helper for safe UUID extraction from storage object paths (<task_id>/<filename>)
create or replace function public.storage_task_id(p_object_name text)
returns uuid
language sql
immutable
as $$
  select case
    when split_part(p_object_name, '/', 1) ~ '^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$'
      then split_part(p_object_name, '/', 1)::uuid
    else null
  end;
$$;

-- -----------------------------------------------------------------------------
-- 4. History Trigger & Attachment Count Guard
-- -----------------------------------------------------------------------------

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
    return new;
  end if;

  return new;
end;
$$;

drop trigger if exists trg_tasks_history on public.tasks;
create trigger trg_tasks_history
  after insert or update on public.tasks
  for each row execute function public.log_task_history();

-- Limit 10 files per task in task_attachments
create or replace function public.enforce_max_10_attachments()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
begin
  if (select count(*) from public.task_attachments where task_id = new.task_id) >= 10 then
    raise exception 'Maximum of 10 attachments per task reached.';
  end if;
  return new;
end;
$$;

drop trigger if exists trg_max_10_attachments on public.task_attachments;
create trigger trg_max_10_attachments
  before insert on public.task_attachments
  for each row execute function public.enforce_max_10_attachments();

-- Limit 10 files per task in private Storage bucket `task-files`
create or replace function public.enforce_max_10_storage_files()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
declare
  v_task_id uuid;
begin
  if new.bucket_id <> 'task-files' then
    return new;
  end if;
  v_task_id := public.storage_task_id(new.name);
  if v_task_id is null then
    raise exception 'Storage path must start with <task_id>/.';
  end if;
  if (
    select count(*)
    from storage.objects
    where bucket_id = 'task-files'
      and public.storage_task_id(name) = v_task_id
  ) >= 10 then
    raise exception 'Maximum of 10 files per task reached in storage.';
  end if;
  return new;
end;
$$;

drop trigger if exists trg_max_10_storage_files on storage.objects;
create trigger trg_max_10_storage_files
  before insert on storage.objects
  for each row execute function public.enforce_max_10_storage_files();

-- -----------------------------------------------------------------------------
-- 5. Column-Level Grants (Hide Credentials Completely from Clients)
-- -----------------------------------------------------------------------------
revoke all on public.staff from anon, authenticated;
grant select (id, staff_number, full_name, created_at) on public.staff to authenticated;
grant insert (staff_number, full_name) on public.staff to authenticated;

revoke all on public.auth_codes from anon, authenticated;

revoke delete on public.tasks from anon, authenticated;
revoke delete on public.task_comments from anon, authenticated;
revoke delete on public.task_completions from anon, authenticated;
revoke delete on public.task_history from anon, authenticated;
revoke delete on public.task_assignments from anon, authenticated;
revoke delete on public.task_workers from anon, authenticated;
revoke delete on public.task_attachments from anon, authenticated;
revoke delete on public.alerts from anon, authenticated;
revoke delete on public.export_log from anon, authenticated;

-- Prevent direct client UPDATEs on server-controlled tables
revoke update on public.tasks from anon, authenticated;
revoke update on public.task_assignments from anon, authenticated;
revoke update on public.task_workers from anon, authenticated;
revoke update on public.task_completions from anon, authenticated;
revoke update on public.task_history from anon, authenticated;
revoke update on public.alerts from anon, authenticated;
revoke insert on public.task_assignments from anon, authenticated;
revoke insert on public.task_workers from anon, authenticated;
revoke insert on public.task_completions from anon, authenticated;
revoke insert on public.task_history from anon, authenticated;
revoke insert on public.alerts from anon, authenticated;

-- -----------------------------------------------------------------------------
-- 6. Enable RLS & Create Policies on Every Table
-- -----------------------------------------------------------------------------
alter table public.staff enable row level security;
alter table public.staff_access_periods enable row level security;
alter table public.user_roles enable row level security;
alter table public.tasks enable row level security;
alter table public.task_assignments enable row level security;
alter table public.task_workers enable row level security;
alter table public.task_completions enable row level security;
alter table public.task_comments enable row level security;
alter table public.task_attachments enable row level security;
alter table public.task_history enable row level security;
alter table public.alerts enable row level security;
alter table public.auth_codes enable row level security;
alter table public.export_log enable row level security;

-- staff
drop policy if exists "staff_select_active" on public.staff;
create policy "staff_select_active" on public.staff
  for select using (public.current_staff_id() is not null);

drop policy if exists "staff_insert_active" on public.staff;
create policy "staff_insert_active" on public.staff
  for insert with check (public.current_staff_id() is not null);

-- staff_access_periods
drop policy if exists "access_periods_select_active" on public.staff_access_periods;
create policy "access_periods_select_active" on public.staff_access_periods
  for select using (public.current_staff_id() is not null);

drop policy if exists "access_periods_insert_role_gated" on public.staff_access_periods;
create policy "access_periods_insert_role_gated" on public.staff_access_periods
  for insert with check (
    public.current_staff_id() is not null
    and proposed_by = public.current_staff_id()
    and (
      status = 'pending'
      or (
        status = 'active'
        and (public.has_role('supervisor') or public.has_role('assistant_manager'))
        and approved_by = public.current_staff_id()
      )
    )
  );

drop policy if exists "access_periods_review_supervisor" on public.staff_access_periods;
create policy "access_periods_review_supervisor" on public.staff_access_periods
  for update
  using (
    status = 'pending'
    and public.has_role('supervisor')
  )
  with check (
    status in ('active', 'declined')
    and approved_by = public.current_staff_id()
    and public.has_role('supervisor')
  );

-- user_roles (ONLY Assistant Managers can manage supervisor / assistant_manager)
drop policy if exists "user_roles_select_active" on public.user_roles;
create policy "user_roles_select_active" on public.user_roles
  for select using (public.current_staff_id() is not null);

drop policy if exists "user_roles_insert_am" on public.user_roles;
create policy "user_roles_insert_am" on public.user_roles
  for insert with check (
    public.has_role('assistant_manager')
    and role in ('supervisor', 'assistant_manager')
  );

drop policy if exists "user_roles_update_am" on public.user_roles;
create policy "user_roles_update_am" on public.user_roles
  for update
  using (
    public.has_role('assistant_manager')
    and role in ('supervisor', 'assistant_manager')
  )
  with check (
    public.has_role('assistant_manager')
    and role in ('supervisor', 'assistant_manager')
  );

drop policy if exists "user_roles_delete_am" on public.user_roles;
create policy "user_roles_delete_am" on public.user_roles
  for delete using (
    public.has_role('assistant_manager')
    and role in ('supervisor', 'assistant_manager')
  );

-- tasks (SELECT strictly gated by access window; INSERT allowed; NO DELETE; NO direct UPDATE)
drop policy if exists "tasks_select_access_window" on public.tasks;
create policy "tasks_select_access_window" on public.tasks
  for select using (public.can_see_task(id));

drop policy if exists "tasks_insert_active" on public.tasks;
create policy "tasks_insert_active" on public.tasks
  for insert with check (
    public.current_staff_id() is not null
    and created_by = public.current_staff_id()
    and status = 'open'
  );

-- task_assignments (read-only from client; server/RPC writes)
drop policy if exists "task_assignments_select_window" on public.task_assignments;
create policy "task_assignments_select_window" on public.task_assignments
  for select using (public.can_see_task(task_id));

-- task_workers (read-only from client; server/RPC writes)
drop policy if exists "task_workers_select_window" on public.task_workers;
create policy "task_workers_select_window" on public.task_workers
  for select using (public.can_see_task(task_id));

-- task_completions (read-only from client; server/RPC writes; NO DELETE)
drop policy if exists "task_completions_select_window" on public.task_completions;
create policy "task_completions_select_window" on public.task_completions
  for select using (public.can_see_task(task_id));

-- task_comments (SELECT + INSERT inside access window; NO DELETE; NO UPDATE)
drop policy if exists "task_comments_select_window" on public.task_comments;
create policy "task_comments_select_window" on public.task_comments
  for select using (public.can_see_task(task_id));

drop policy if exists "task_comments_insert_window" on public.task_comments;
create policy "task_comments_insert_window" on public.task_comments
  for insert with check (
    public.can_see_task(task_id)
    and author_id = public.current_staff_id()
  );

-- task_attachments (SELECT + INSERT inside access window; NO DELETE)
drop policy if exists "task_attachments_select_window" on public.task_attachments;
create policy "task_attachments_select_window" on public.task_attachments
  for select using (public.can_see_task(task_id));

drop policy if exists "task_attachments_insert_window" on public.task_attachments;
create policy "task_attachments_insert_window" on public.task_attachments
  for insert with check (
    public.can_see_task(task_id)
    and uploaded_by = public.current_staff_id()
  );

-- task_history (read-only inside access window; trigger/RPC writes; NO DELETE)
drop policy if exists "task_history_select_window" on public.task_history;
create policy "task_history_select_window" on public.task_history
  for select using (public.can_see_task(task_id));

-- alerts (recipient-only SELECT; server/RPC writes)
drop policy if exists "alerts_select_recipient" on public.alerts;
create policy "alerts_select_recipient" on public.alerts
  for select using (
    public.current_staff_id() is not null
    and recipient_id = public.current_staff_id()
  );

-- auth_codes (completely blocked from client roles)
drop policy if exists "auth_codes_deny_all" on public.auth_codes;
create policy "auth_codes_deny_all" on public.auth_codes
  for all using (false) with check (false);

-- export_log (strictly scoped to each user's own profile)
drop policy if exists "export_log_select_privileged" on public.export_log;
drop policy if exists "export_log_select_own" on public.export_log;
create policy "export_log_select_own" on public.export_log
  for select using (exporter_id = public.current_staff_id());

-- -----------------------------------------------------------------------------
-- 7. Private Storage Bucket: task-files (Photos, Videos & PDFs, <= 10 MB, max 10/task)
-- -----------------------------------------------------------------------------
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values (
  'task-files',
  'task-files',
  false,
  10485760,
  array['image/jpeg', 'image/png', 'image/webp', 'image/gif', 'video/mp4', 'video/webm', 'video/quicktime', 'video/3gpp', 'application/pdf']
)
on conflict (id) do update
  set public = false,
      file_size_limit = 10485760,
      allowed_mime_types = array['image/jpeg', 'image/png', 'image/webp', 'image/gif', 'video/mp4', 'video/webm', 'video/quicktime', 'video/3gpp', 'application/pdf'];

drop policy if exists "task_files_select_window" on storage.objects;
create policy "task_files_select_window" on storage.objects
  for select using (
    bucket_id = 'task-files'
    and public.storage_task_id(name) is not null
    and public.can_see_task(public.storage_task_id(name))
  );

drop policy if exists "task_files_insert_window" on storage.objects;
create policy "task_files_insert_window" on storage.objects
  for insert with check (
    bucket_id = 'task-files'
    and public.storage_task_id(name) is not null
    and public.can_see_task(public.storage_task_id(name))
  );

-- -----------------------------------------------------------------------------
-- 8. Owner Account Seed (NO PIN set) + Prototype 24h One-Time Activation Code
--    NOTE: Remove or rotate the default '123456' seed before production launch.
-- -----------------------------------------------------------------------------
do $$
declare
  v_owner_id uuid;
  v_has_pin boolean;
begin
  select id, (pin_hash is not null)
    into v_owner_id, v_has_pin
    from public.staff
   where staff_number = 'Kgn71590';

  if v_owner_id is null then
    insert into public.staff (staff_number, full_name, pin_hash)
    values ('Kgn71590', 'Dennis Githinji', null)
    returning id into v_owner_id;
    v_has_pin := false;
  end if;

  if not exists (
    select 1 from public.staff_access_periods
    where staff_id = v_owner_id and status = 'active'
  ) then
    insert into public.staff_access_periods (staff_id, status, proposed_by, approved_by, start_at)
    values (v_owner_id, 'active', v_owner_id, v_owner_id, now());
  end if;

  insert into public.user_roles (staff_id, role)
  values (v_owner_id, 'owner'), (v_owner_id, 'assistant_manager')
  on conflict (staff_id, role) do nothing;

  -- PROTOTYPE FIRST-RUN ONLY: one-time activation code '123456' valid for 24 hours
  if not v_has_pin and not exists (
    select 1 from public.auth_codes
     where staff_id = v_owner_id
       and purpose = 'activation'
       and used_at is null
       and expires_at > now()
  ) then
    insert into public.auth_codes (staff_id, purpose, code_hash, issued_by, expires_at)
    values (
      v_owner_id,
      'activation',
      crypt('123456', gen_salt('bf', 10)),
      v_owner_id,
      now() + interval '24 hours'
    );
  end if;
end;
$$;
