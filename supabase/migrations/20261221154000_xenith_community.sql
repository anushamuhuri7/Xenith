create table public.community_profiles (
    user_id uuid primary key references auth.users(id) on delete cascade,
    friend_code text not null unique,
    display_name text not null check (length(display_name) between 1 and 40),
    created_at timestamptz not null default now()
);

create table public.community_stats (
    user_id uuid primary key references public.community_profiles(user_id) on delete cascade,
    habit_score integer not null default 100 check (habit_score between 0 and 100),
    current_streak integer not null default 0 check (current_streak >= 0),
    screen_time_minutes integer not null default 0 check (screen_time_minutes >= 0),
    completed_breaks integer not null default 0 check (completed_breaks >= 0),
    overrides_used integer not null default 0 check (overrides_used >= 0),
    updated_at timestamptz not null default now()
);

create table public.friend_requests (
    id uuid primary key default gen_random_uuid(),
    sender_id uuid not null references public.community_profiles(user_id) on delete cascade,
    receiver_id uuid not null references public.community_profiles(user_id) on delete cascade,
    status text not null default 'pending' check (status in ('pending', 'accepted', 'declined')),
    created_at timestamptz not null default now(),
    responded_at timestamptz,
    constraint friend_requests_distinct_users check (sender_id <> receiver_id)
);

create unique index friend_requests_one_pending_direction
    on public.friend_requests(sender_id, receiver_id) where status = 'pending';
create unique index friend_requests_one_accepted_pair
    on public.friend_requests(least(sender_id, receiver_id), greatest(sender_id, receiver_id))
    where status = 'accepted';
create index friend_requests_receiver_pending
    on public.friend_requests(receiver_id, created_at desc) where status = 'pending';

alter table public.community_profiles enable row level security;
alter table public.community_stats enable row level security;
alter table public.friend_requests enable row level security;

create policy "profiles visible to self and request contacts"
    on public.community_profiles for select to authenticated
    using (
        user_id = (select auth.uid()) or exists (
            select 1 from public.friend_requests r
            where r.status in ('pending', 'accepted')
              and ((r.sender_id = (select auth.uid()) and r.receiver_id = user_id)
                or (r.receiver_id = (select auth.uid()) and r.sender_id = user_id))
        )
    );

create policy "users update own profile"
    on public.community_profiles for update to authenticated
    using (user_id = (select auth.uid()))
    with check (user_id = (select auth.uid()));

create policy "stats visible to self and accepted friends"
    on public.community_stats for select to authenticated
    using (
        user_id = (select auth.uid()) or exists (
            select 1 from public.friend_requests r
            where r.status = 'accepted'
              and ((r.sender_id = (select auth.uid()) and r.receiver_id = user_id)
                or (r.receiver_id = (select auth.uid()) and r.sender_id = user_id))
        )
    );

create policy "users insert own stats"
    on public.community_stats for insert to authenticated
    with check (user_id = (select auth.uid()));

create policy "users update own stats"
    on public.community_stats for update to authenticated
    using (user_id = (select auth.uid()))
    with check (user_id = (select auth.uid()));

create policy "request participants read requests"
    on public.friend_requests for select to authenticated
    using (sender_id = (select auth.uid()) or receiver_id = (select auth.uid()));

create policy "receiver responds to pending requests"
    on public.friend_requests for update to authenticated
    using (receiver_id = (select auth.uid()) and status = 'pending')
    with check (receiver_id = (select auth.uid()) and status in ('accepted', 'declined'));

create function public.create_community_profile_for_new_user()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
    safe_name text;
begin
    safe_name := left(trim(coalesce(new.raw_user_meta_data ->> 'display_name', 'Xenith user')), 40);
    if safe_name = '' then safe_name := 'Xenith user'; end if;

    insert into public.community_profiles(user_id, friend_code, display_name)
    values (
        new.id,
        upper(substr(replace(gen_random_uuid()::text, '-', ''), 1, 10)),
        safe_name
    );

    insert into public.community_stats(user_id) values (new.id);
    return new;
end;
$$;

create trigger on_auth_user_created_community_profile
    after insert on auth.users
    for each row execute function public.create_community_profile_for_new_user();

create function public.send_friend_request_by_code(p_friend_code text)
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
    caller_id uuid := auth.uid();
    recipient_id uuid;
    request_id uuid;
begin
    if caller_id is null then raise exception 'Authentication required'; end if;
    select p.user_id into recipient_id
    from public.community_profiles p
    where p.friend_code = upper(trim(p_friend_code));
    if recipient_id is null then raise exception 'No Xenith user matches that ID'; end if;
    if recipient_id = caller_id then raise exception 'You cannot connect to your own ID'; end if;
    if exists (
        select 1 from public.friend_requests r
        where r.status = 'accepted'
          and least(r.sender_id, r.receiver_id) = least(caller_id, recipient_id)
          and greatest(r.sender_id, r.receiver_id) = greatest(caller_id, recipient_id)
    ) then raise exception 'You are already connected'; end if;
    if exists (
        select 1 from public.friend_requests r
        where r.status = 'pending'
          and ((r.sender_id = caller_id and r.receiver_id = recipient_id)
            or (r.sender_id = recipient_id and r.receiver_id = caller_id))
    ) then raise exception 'A connection request is already pending'; end if;

    insert into public.friend_requests(sender_id, receiver_id)
    values (caller_id, recipient_id) returning id into request_id;
    return request_id;
end;
$$;

create function public.respond_to_friend_request(p_request_id uuid, p_accept boolean)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
    changed_count integer;
begin
    if auth.uid() is null then raise exception 'Authentication required'; end if;
    update public.friend_requests
       set status = case when p_accept then 'accepted' else 'declined' end,
           responded_at = now()
     where id = p_request_id
       and receiver_id = auth.uid()
       and status = 'pending';
    get diagnostics changed_count = row_count;
    if changed_count = 0 then raise exception 'Request is missing or already answered'; end if;
end;
$$;

revoke all on function public.send_friend_request_by_code(text) from public;
grant execute on function public.send_friend_request_by_code(text) to authenticated;
revoke all on function public.respond_to_friend_request(uuid, boolean) from public;
grant execute on function public.respond_to_friend_request(uuid, boolean) to authenticated;

grant select, update on public.community_profiles to authenticated;
grant select, insert, update on public.community_stats to authenticated;
grant select, update on public.friend_requests to authenticated;
