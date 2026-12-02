-- ============================================================================
-- MAILBOX MOCK DATA: TEMPORARY. DELETE THIS FILE BEFORE PUSHING.
-- Local H2 demo only (never Supabase). Nothing loads it unless you pass it on the
-- command line, so deleting this one file removes the mock completely:
--
--   .\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=local" "-Dspring-boot.run.arguments=--spring.sql.init.data-locations=classpath:db/local-data.sql,classpath:db/mailbox-demo-data.sql"
--
-- Sign in as 00000000-0000-0000-0000-000000000001 / local-demo. That user's mailbox gets:
--   * a NEW pending request from Riley (Accept/Decline work for real)
--   * an unread "Casey accepted your request" alert
--   * an already-read "Taylor declined your request" alert
--   * Jordan's request plus an unread "Jordan canceled" alert
-- ============================================================================
update profiles set username = 'Alex' where user_id = '00000000-0000-0000-0000-000000000001';
insert into profiles(user_id, username, first_name, school_name, onboarding_completed) values
    ('00000000-0000-0000-0000-000000000091', 'Riley (mock)', 'Riley', 'Demo University', true),
    ('00000000-0000-0000-0000-000000000092', 'Casey (mock)', 'Casey', 'Demo University', true),
    ('00000000-0000-0000-0000-000000000093', 'Taylor (mock)', 'Taylor', 'Demo University', true),
    ('00000000-0000-0000-0000-000000000094', 'Jordan (mock)', 'Jordan', 'Demo University', true);
-- All mock users learn Java, which user 1 teaches, so accepting is a valid match.
insert into user_skills(user_id, skill_id, skill_type) values
    ('00000000-0000-0000-0000-000000000091', 1, 'learn'),
    ('00000000-0000-0000-0000-000000000092', 1, 'learn'),
    ('00000000-0000-0000-0000-000000000093', 1, 'learn'),
    ('00000000-0000-0000-0000-000000000094', 1, 'learn');

insert into match_requests(sender_id, receiver_id, skill_id, status, created_at, status_updated_at) values
    ('00000000-0000-0000-0000-000000000091', '00000000-0000-0000-0000-000000000001', 1, 'pending',
        current_timestamp - interval '20' minute, current_timestamp - interval '20' minute),
    ('00000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000092', 1, 'accepted',
        current_timestamp - interval '2' day, current_timestamp - interval '3' hour),
    ('00000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000093', 1, 'declined',
        current_timestamp - interval '5' day, current_timestamp - interval '4' day),
    ('00000000-0000-0000-0000-000000000094', '00000000-0000-0000-0000-000000000001', 1, 'canceled',
        current_timestamp - interval '1' day, current_timestamp - interval '6' hour);

insert into notifications(recipient_id, event_type, message, match_request_id, is_read, created_at, event_key)
select '00000000-0000-0000-0000-000000000001', 'match', 'Riley (mock) sent you a match request for Java.',
       request_id, false, created_at, random_uuid()
from match_requests where sender_id = '00000000-0000-0000-0000-000000000091';
insert into notifications(recipient_id, event_type, message, match_request_id, is_read, created_at, event_key)
select '00000000-0000-0000-0000-000000000001', 'match', 'Casey (mock) accepted your match request for Java.',
       request_id, false, status_updated_at, random_uuid()
from match_requests where receiver_id = '00000000-0000-0000-0000-000000000092';
insert into notifications(recipient_id, event_type, message, match_request_id, is_read, created_at, event_key)
select '00000000-0000-0000-0000-000000000001', 'match', 'Taylor (mock) declined your match request for Java.',
       request_id, true, status_updated_at, random_uuid()
from match_requests where receiver_id = '00000000-0000-0000-0000-000000000093';
insert into notifications(recipient_id, event_type, message, match_request_id, is_read, created_at, event_key)
select '00000000-0000-0000-0000-000000000001', 'match', 'Jordan (mock) sent you a match request for Java.',
       request_id, true, created_at, random_uuid()
from match_requests where sender_id = '00000000-0000-0000-0000-000000000094';
insert into notifications(recipient_id, event_type, message, match_request_id, is_read, created_at, event_key)
select '00000000-0000-0000-0000-000000000001', 'match', 'Jordan (mock) canceled their match request for Java.',
       request_id, false, status_updated_at, random_uuid()
from match_requests where sender_id = '00000000-0000-0000-0000-000000000094';
