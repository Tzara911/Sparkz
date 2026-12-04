-- Local-only fixture: an accepted, completed session to exercise the #56 rating form.
insert into match_requests(sender_id, receiver_id, skill_id, status)
values ('00000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000002', 1, 'accepted');

insert into learning_sessions(match_request_id, proposed_by, teacher_id, learner_id,
    scheduled_start, scheduled_end, mode, status, message)
select request_id, sender_id, sender_id, receiver_id,
    current_timestamp - interval '3' hour, current_timestamp - interval '2' hour,
    'online', 'accepted', 'Local demo session: rate either participant account.'
from match_requests where status = 'accepted' order by request_id desc fetch first 1 row only;
