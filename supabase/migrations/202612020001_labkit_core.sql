create extension if not exists pgcrypto;

create table public.profiles (
  id uuid primary key references auth.users(id) on delete cascade,
  full_name text not null default '', email text not null default '',
  student_id text unique, department text, phone text,
  role text not null default 'student' check (role in ('student','admin')),
  created_at timestamptz not null default now(), updated_at timestamptz not null default now()
);
create table public.categories (
  id uuid primary key default gen_random_uuid(), name text not null unique,
  description text, image_path text, is_active boolean not null default true,
  created_at timestamptz not null default now()
);
create table public.equipment (
  id uuid primary key default gen_random_uuid(), category_id uuid references public.categories(id) on delete set null,
  name text not null, slug text not null unique, short_description text not null default '', description text not null default '',
  specifications jsonb not null default '{}'::jsonb, image_paths jsonb not null default '[]'::jsonb,
  included_accessories jsonb not null default '[]'::jsonb, handling_instructions text not null default '',
  rental_fee numeric(10,2) not null default 0 check (rental_fee >= 0), deposit_amount numeric(10,2) not null default 0 check (deposit_amount >= 0),
  total_quantity integer not null default 0 check (total_quantity >= 0), unavailable_quantity integer not null default 0 check (unavailable_quantity >= 0 and unavailable_quantity <= total_quantity),
  is_active boolean not null default true, created_at timestamptz not null default now(), updated_at timestamptz not null default now()
);
create table public.rental_requests (
  id uuid primary key default gen_random_uuid(), request_number text not null unique default ('LK-' || upper(substr(encode(gen_random_bytes(5),'hex'),1,8))),
  student_id uuid not null references public.profiles(id) on delete restrict,
  start_date date not null, end_date date not null, status text not null default 'Pending' check(status in ('Pending','Approved','Rejected','Active','Completed','Cancelled','Overdue')),
  purpose text, student_note text, admin_note text, reviewed_by uuid references public.profiles(id) on delete set null,
  reviewed_at timestamptz, created_at timestamptz not null default now(), updated_at timestamptz not null default now(),
  check(end_date >= start_date)
);
create table public.rental_request_items (
 id uuid primary key default gen_random_uuid(), rental_request_id uuid not null references public.rental_requests(id) on delete cascade,
 equipment_id uuid not null references public.equipment(id) on delete restrict, quantity integer not null check(quantity > 0),
 agreed_rental_fee numeric(10,2) not null check(agreed_rental_fee >= 0), agreed_deposit numeric(10,2) not null check(agreed_deposit >= 0), unique(rental_request_id,equipment_id)
);
create table public.rental_transactions (
 id uuid primary key default gen_random_uuid(), rental_request_id uuid not null unique references public.rental_requests(id) on delete restrict,
 issued_by uuid references public.profiles(id) on delete set null, issued_at timestamptz, due_at timestamptz,
 returned_by uuid references public.profiles(id) on delete set null, returned_at timestamptz,
 issued_condition text, returned_condition text, issued_accessories jsonb not null default '[]'::jsonb,
 returned_accessories jsonb not null default '[]'::jsonb, return_notes text, returned_quantity integer,
 created_at timestamptz not null default now(), check(returned_quantity is null or returned_quantity >= 0)
);
create table public.notifications (
 id uuid primary key default gen_random_uuid(), user_id uuid not null references public.profiles(id) on delete cascade,
 title text not null, message text not null, type text not null default 'info', read_at timestamptz, created_at timestamptz not null default now()
);
create table public.audit_logs (
 id uuid primary key default gen_random_uuid(), actor_id uuid references public.profiles(id) on delete set null,
 action text not null, entity_type text not null, entity_id uuid, metadata jsonb not null default '{}'::jsonb, created_at timestamptz not null default now()
);
create index rental_requests_student_idx on public.rental_requests(student_id,created_at desc);
create index rental_requests_dates_idx on public.rental_requests(start_date,end_date,status);
create index rental_items_equipment_idx on public.rental_request_items(equipment_id,rental_request_id);
create index notifications_user_idx on public.notifications(user_id,created_at desc);

create or replace function public.is_admin() returns boolean language sql stable security definer set search_path=public as $$
 select exists(select 1 from public.profiles where id=auth.uid() and role='admin')
$$;
revoke all on function public.is_admin() from public; grant execute on function public.is_admin() to anon, authenticated;

create or replace function public.provision_profile() returns trigger language plpgsql security definer set search_path=public as $$
begin
 insert into public.profiles(id,full_name,email,student_id,department,role)
 values(new.id,coalesce(new.raw_user_meta_data->>'full_name',''),new.email, nullif(new.raw_user_meta_data->>'student_id',''),nullif(new.raw_user_meta_data->>'department',''),'student');
 return new;
end $$;
create trigger on_auth_user_created after insert on auth.users for each row execute function public.provision_profile();

create or replace function public.available_quantity(p_equipment uuid,p_start date,p_end date) returns integer
language sql stable security definer set search_path=public as $$
 select greatest(0,e.total_quantity-e.unavailable_quantity-coalesce((
   select sum(i.quantity)::integer from public.rental_request_items i join public.rental_requests r on r.id=i.rental_request_id
   where i.equipment_id=e.id and r.status in ('Approved','Active','Overdue') and r.start_date<=p_end and r.end_date>=p_start
 ),0)) from public.equipment e where e.id=p_equipment and e.is_active
$$;

create or replace function public.create_rental_request(p_equipment_id uuid,p_quantity integer,p_start date,p_end date,p_purpose text default null,p_note text default null)
returns uuid language plpgsql security definer set search_path=public as $$
declare e public.equipment%rowtype; rid uuid;
begin
 if auth.uid() is null then raise exception 'Authentication required'; end if;
 if p_start < current_date or p_end < p_start then raise exception 'Invalid rental dates'; end if;
 if p_quantity < 1 then raise exception 'Quantity must be positive'; end if;
 select * into e from public.equipment where id=p_equipment_id and is_active for share;
 if not found then raise exception 'Equipment is unavailable'; end if;
 if public.available_quantity(p_equipment_id,p_start,p_end)<p_quantity then raise exception 'Requested quantity is not available for these dates'; end if;
 insert into public.rental_requests(student_id,start_date,end_date,purpose,student_note) values(auth.uid(),p_start,p_end,p_purpose,p_note) returning id into rid;
 insert into public.rental_request_items(rental_request_id,equipment_id,quantity,agreed_rental_fee,agreed_deposit) values(rid,e.id,p_quantity,e.rental_fee,e.deposit_amount);
 insert into public.notifications(user_id,title,message,type) values(auth.uid(),'Request submitted','Your request '||(select request_number from public.rental_requests where id=rid)||' is awaiting review.','rental');
 return rid;
end $$;

create or replace function public.approve_rental_request(p_request_id uuid,p_admin_note text default null) returns void
language plpgsql security definer set search_path=public as $$
declare r public.rental_requests%rowtype; i record;
begin
 if not public.is_admin() then raise exception 'Administrator access required'; end if;
 select * into r from public.rental_requests where id=p_request_id for update;
 if not found or r.status<>'Pending' then raise exception 'Request is not pending'; end if;
 -- Serialize approvals for each equipment row to avoid overselling on overlapping dates.
 for i in select * from public.rental_request_items where rental_request_id=r.id loop
   perform 1 from public.equipment where id=i.equipment_id for update;
   if public.available_quantity(i.equipment_id,r.start_date,r.end_date)<i.quantity then raise exception 'Insufficient stock for %',i.equipment_id; end if;
 end loop;
 update public.rental_requests set status='Approved',admin_note=p_admin_note,reviewed_by=auth.uid(),reviewed_at=now(),updated_at=now() where id=r.id;
 insert into public.notifications(user_id,title,message,type) values(r.student_id,'Request approved','Your request '||r.request_number||' was approved. Coordinate pickup with your lab team.','rental');
 insert into public.audit_logs(actor_id,action,entity_type,entity_id) values(auth.uid(),'approve','rental_request',r.id);
end $$;
create or replace function public.reject_rental_request(p_request_id uuid,p_admin_note text default null) returns void language plpgsql security definer set search_path=public as $$
declare r public.rental_requests%rowtype; begin
 if not public.is_admin() then raise exception 'Administrator access required'; end if;
 update public.rental_requests set status='Rejected',admin_note=p_admin_note,reviewed_by=auth.uid(),reviewed_at=now(),updated_at=now() where id=p_request_id and status='Pending' returning * into r;
 if not found then raise exception 'Request is not pending'; end if;
 insert into public.notifications(user_id,title,message,type) values(r.student_id,'Request update','Your request '||r.request_number||' was not approved.','rental');
 insert into public.audit_logs(actor_id,action,entity_type,entity_id) values(auth.uid(),'reject','rental_request',r.id);
end $$;

create or replace function public.issue_rental(p_request_id uuid,p_due_at timestamptz,p_condition text,p_accessories jsonb default '[]',p_note text default null) returns void
language plpgsql security definer set search_path=public as $$
declare r public.rental_requests%rowtype; begin
 if not public.is_admin() then raise exception 'Administrator access required'; end if;
 select * into r from public.rental_requests where id=p_request_id for update;
 if not found or r.status<>'Approved' then raise exception 'Only approved rentals can be issued'; end if;
 if p_due_at is null or p_due_at < now() then raise exception 'Due date must be in the future'; end if;
 insert into public.rental_transactions(rental_request_id,issued_by,issued_at,due_at,issued_condition,issued_accessories,return_notes) values(r.id,auth.uid(),now(),p_due_at,p_condition,coalesce(p_accessories,'[]'),p_note);
 update public.rental_requests set status='Active',updated_at=now() where id=r.id;
 insert into public.notifications(user_id,title,message,type) values(r.student_id,'Equipment issued','Your rental '||r.request_number||' is active. Due '||p_due_at::date||'.','rental');
 insert into public.audit_logs(actor_id,action,entity_type,entity_id) values(auth.uid(),'issue','rental_request',r.id);
end $$;

create or replace function public.return_rental(p_request_id uuid,p_condition text,p_returned_accessories jsonb default '[]',p_notes text default null,p_unavailable_units integer default 0) returns void
language plpgsql security definer set search_path=public as $$
declare r public.rental_requests%rowtype; i record; tx public.rental_transactions%rowtype;
begin
 if not public.is_admin() then raise exception 'Administrator access required'; end if;
 select * into r from public.rental_requests where id=p_request_id for update;
 if not found or r.status not in ('Active','Overdue') then raise exception 'Rental is not active'; end if;
 select * into tx from public.rental_transactions where rental_request_id=r.id for update;
 if not found or tx.returned_at is not null then raise exception 'Return has already been recorded'; end if;
 if p_unavailable_units<0 then raise exception 'Invalid unavailable quantity'; end if;
 update public.rental_transactions set returned_by=auth.uid(),returned_at=now(),returned_condition=p_condition,returned_accessories=coalesce(p_returned_accessories,'[]'),return_notes=p_notes where id=tx.id;
 update public.rental_requests set status='Completed',updated_at=now() where id=r.id;
 if p_unavailable_units>0 then
   for i in select * from public.rental_request_items where rental_request_id=r.id loop
     update public.equipment set unavailable_quantity=least(total_quantity,unavailable_quantity+p_unavailable_units),updated_at=now() where id=i.equipment_id;
   end loop;
 end if;
 insert into public.notifications(user_id,title,message,type) values(r.student_id,'Equipment returned','Your rental '||r.request_number||' has been returned and recorded.','rental');
 insert into public.audit_logs(actor_id,action,entity_type,entity_id,metadata) values(auth.uid(),'return','rental_request',r.id,jsonb_build_object('unavailable_units',p_unavailable_units));
end $$;

create or replace function public.cancel_rental_request(p_request_id uuid) returns void language plpgsql security definer set search_path=public as $$
begin
 update public.rental_requests set status='Cancelled',updated_at=now() where id=p_request_id and student_id=auth.uid() and status='Pending';
 if not found then raise exception 'Only your pending requests can be cancelled'; end if;
end $$;

create or replace function public.refresh_overdue_rentals() returns integer language plpgsql security definer set search_path=public as $$
declare n integer; begin
 if not public.is_admin() then raise exception 'Administrator access required'; end if;
 update public.rental_requests r set status='Overdue',updated_at=now() from public.rental_transactions t
 where t.rental_request_id=r.id and r.status='Active' and t.due_at<now(); get diagnostics n=row_count; return n;
end $$;

alter table public.profiles enable row level security;
alter table public.categories enable row level security;
alter table public.equipment enable row level security;
alter table public.rental_requests enable row level security;
alter table public.rental_request_items enable row level security;
alter table public.rental_transactions enable row level security;
alter table public.notifications enable row level security;
alter table public.audit_logs enable row level security;
create policy profiles_read_self_or_admin on public.profiles for select to authenticated using(id=auth.uid() or public.is_admin());
create policy profiles_update_self_or_admin on public.profiles for update to authenticated using(id=auth.uid() or public.is_admin()) with check((id=auth.uid() and role='student') or public.is_admin());
create policy categories_public_read on public.categories for select using(is_active or public.is_admin());
create policy categories_admin_all on public.categories for all to authenticated using(public.is_admin()) with check(public.is_admin());
create policy equipment_public_read on public.equipment for select using(is_active or public.is_admin());
create policy equipment_admin_all on public.equipment for all to authenticated using(public.is_admin()) with check(public.is_admin());
create policy requests_read_own_or_admin on public.rental_requests for select to authenticated using(student_id=auth.uid() or public.is_admin());
create policy requests_insert_own on public.rental_requests for insert to authenticated with check(student_id=auth.uid() and status='Pending');
create policy requests_admin_update on public.rental_requests for update to authenticated using(public.is_admin()) with check(public.is_admin());
create policy items_read_own_or_admin on public.rental_request_items for select to authenticated using(exists(select 1 from public.rental_requests r where r.id=rental_request_id and (r.student_id=auth.uid() or public.is_admin())));
create policy transactions_read_own_or_admin on public.rental_transactions for select to authenticated using(exists(select 1 from public.rental_requests r where r.id=rental_request_id and (r.student_id=auth.uid() or public.is_admin())));
create policy transactions_admin_all on public.rental_transactions for all to authenticated using(public.is_admin()) with check(public.is_admin());
create policy notifications_read_own_or_admin on public.notifications for select to authenticated using(user_id=auth.uid() or public.is_admin());
create policy notifications_update_own_or_admin on public.notifications for update to authenticated using(user_id=auth.uid() or public.is_admin()) with check(user_id=auth.uid() or public.is_admin());
create policy notifications_admin_insert on public.notifications for insert to authenticated with check(public.is_admin());
create policy audit_admin_read on public.audit_logs for select to authenticated using(public.is_admin());
create policy audit_admin_insert on public.audit_logs for insert to authenticated with check(public.is_admin());

-- Table privileges are required in addition to RLS policies for PostgREST.
grant select on public.categories, public.equipment to anon, authenticated;
grant insert, update, delete on public.categories, public.equipment to authenticated;
grant select, update on public.profiles to authenticated;
grant select on public.rental_requests, public.rental_request_items, public.rental_transactions to authenticated;
grant select, update(read_at) on public.notifications to authenticated;
grant select on public.audit_logs to authenticated;

revoke all on function public.create_rental_request(uuid,integer,date,date,text,text) from public;
grant execute on function public.create_rental_request(uuid,integer,date,date,text,text) to authenticated;
revoke all on function public.approve_rental_request(uuid,text),public.reject_rental_request(uuid,text),public.issue_rental(uuid,timestamptz,text,jsonb,text),public.return_rental(uuid,text,jsonb,text,integer),public.refresh_overdue_rentals() from public;
grant execute on function public.approve_rental_request(uuid,text),public.reject_rental_request(uuid,text),public.issue_rental(uuid,timestamptz,text,jsonb,text),public.return_rental(uuid,text,jsonb,text,integer),public.refresh_overdue_rentals() to authenticated;
revoke all on function public.cancel_rental_request(uuid) from public; grant execute on function public.cancel_rental_request(uuid) to authenticated;

insert into storage.buckets(id,name,public,file_size_limit,allowed_mime_types) values('equipment-images','equipment-images',true,5242880,array['image/jpeg','image/png','image/webp']) on conflict(id) do nothing;
create policy equipment_images_public_read on storage.objects for select using(bucket_id='equipment-images');
create policy equipment_images_admin_insert on storage.objects for insert to authenticated with check(bucket_id='equipment-images' and public.is_admin());
create policy equipment_images_admin_update on storage.objects for update to authenticated using(bucket_id='equipment-images' and public.is_admin()) with check(bucket_id='equipment-images' and public.is_admin());
create policy equipment_images_admin_delete on storage.objects for delete to authenticated using(bucket_id='equipment-images' and public.is_admin());

