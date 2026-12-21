-- Friend code lookup needs elevated read access, but must only be callable by signed-in users.
revoke execute on function public.create_community_profile_for_new_user() from public, anon, authenticated;
revoke execute on function public.send_friend_request_by_code(text) from public, anon;
grant execute on function public.send_friend_request_by_code(text) to authenticated;

-- The response RPC uses caller privileges and the receiver-only update policy.
create or replace function public.respond_to_friend_request(p_request_id uuid, p_accept boolean)
returns void language plpgsql set search_path = '' as $$
declare changed_count integer;
begin
    if auth.uid() is null then raise exception 'Authentication required'; end if;
    update public.friend_requests
       set status = case when p_accept then 'accepted' else 'declined' end,
           responded_at = now()
     where id = p_request_id and receiver_id = auth.uid() and status = 'pending';
    get diagnostics changed_count = row_count;
    if changed_count = 0 then raise exception 'Request is missing or already answered'; end if;
end;
$$;
revoke execute on function public.respond_to_friend_request(uuid, boolean) from public, anon;
grant execute on function public.respond_to_friend_request(uuid, boolean) to authenticated;
