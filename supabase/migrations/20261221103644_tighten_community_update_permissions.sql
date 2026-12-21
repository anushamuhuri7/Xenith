revoke update on table public.community_profiles from authenticated;
grant update (display_name) on table public.community_profiles to authenticated;

revoke update on table public.friend_requests from authenticated;
grant update (status, responded_at) on table public.friend_requests to authenticated;

revoke execute on function public.send_friend_request_by_code(text) from public, anon;
grant execute on function public.send_friend_request_by_code(text) to authenticated;
