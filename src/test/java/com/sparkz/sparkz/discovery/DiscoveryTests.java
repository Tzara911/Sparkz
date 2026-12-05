package com.sparkz.sparkz.discovery;

import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class DiscoveryTests {
    static final UUID A = id(1), B = id(2), C = id(3), D = id(4);
    @Autowired JdbcClient db;
    @Autowired DiscoveryService service;
    @Autowired MockMvc mvc;
    static UUID id(int n) { return UUID.fromString("00000000-0000-0000-0000-%012d".formatted(n)); }

    @BeforeEach void seed() {
        db.sql("update profiles set school_name = 'Demo University', onboarding_completed = true, account_status = 'active', email = 'private@example.com', address = 'Private address', phone = 'private', dob = date '2000-01-01'").update();
        db.sql("insert into profiles(user_id, username, school_name, onboarding_completed) values (:c,'Casey','Demo University',true),(:d,'Drew','Demo University',true)").param("c",C).param("d",D).update();
        db.sql("insert into skills(skill_id, skill_name) values (20,'Guitar'), (21,'Piano')").update();
        db.sql("insert into user_skills values (:a,20,'learn'), (:b,20,'teach'), (:c,20,'teach'), (:d,21,'teach')").param("a",A).param("b",B).param("c",C).param("d",D).update();
        db.sql("insert into profile_available_days values (:a,1),(:a,2),(:b,2),(:c,1),(:c,2)").param("a",A).param("b",B).param("c",C).update();
        db.sql("insert into profile_available_slots(user_id,day_of_week,start_time,end_time) values (:b,2,time '10:00:00',time '11:00:00')").param("b",B).update();
    }

    @Test void deletedParticipantsRemainVisibleAndOnlyTheirSurvivingParticipantCanCloseRequests() throws Exception {
        db.sql("insert into match_requests(sender_id,receiver_id,skill_id) values (null,:a,20),(:a,null,20),(:b,:a,1)")
            .param("a", A).param("b", B).update();
        for (var sort : DiscoveryService.RequestSort.values()) {
            mvc.perform(get("/api/discovery/incoming?sort="+sort).with(user(A.toString())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[?(@.request.senderId == null && @.partner == null && @.canAccept == false)]").isNotEmpty());
        }
        for (boolean incoming : List.of(true, false)) {
            String direction = incoming ? "incoming" : "outgoing";
            String column = incoming ? "sender_id" : "receiver_id";
            long id = db.sql("select request_id from match_requests where "+column+" is null").query(Long.class).single();
            mvc.perform(get("/api/match-requests?direction="+direction).with(user(A.toString())))
                .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.id == "+id+")]").isNotEmpty());
            String path = "/api/match-requests/"+id;
            String close = incoming ? "Declined" : "Canceled";
            if (incoming) mvc.perform(patch(path).with(user(A.toString())).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"Accepted\"}"))
                .andExpect(status().isUnprocessableEntity());
            for (UUID actor : List.of(B, A)) {
                mvc.perform(patch(path).with(user(actor.toString())).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\""+close+"\"}"))
                    .andExpect(actor.equals(A) ? status().isOk() : status().isNotFound());
            }
        }
    }

    @Test void prioritizesReciprocalThenCommonDaysAndExplainsMatches() {
        var page = service.browse(A,null,null,null,false,0,20);
        assertThat(page.profiles()).extracting(DiscoveryService.Person::userId).containsExactly(B,C,D);
        var first = page.profiles().get(0);
        assertThat(first.reciprocal()).isTrue();
        assertThat(first.canLearn()).extracting(DiscoveryService.Skill::skillName).containsExactly("Guitar");
        assertThat(first.canTeach()).extracting(DiscoveryService.Skill::skillName).containsExactly("Java");
        assertThat(first.commonDays()).containsExactly(2);
        assertThat(first.reasons()).anyMatch(s -> s.contains("learn Guitar")).anyMatch(s -> s.contains("teach Java"));
        assertThat(service.browse(A,null,null,null,true,0,20).profiles()).extracting(DiscoveryService.Person::userId).containsExactly(B,C);
        db.sql("delete from user_skills where user_id=:b and skill_id=1").param("b",B).update();
        assertThat(service.browse(A,null,null,null,true,0,20).profiles()).extracting(DiscoveryService.Person::userId).containsExactly(B,C);
    }

    @Test void skillRoleDayFiltersAndPagination() throws Exception {
        mvc.perform(get("/api/discovery?skillId=20&skillType=teach&day=1").with(user(A.toString())))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.profiles[0].userId").value(C.toString()));
        mvc.perform(get("/api/discovery?skillId=20&skillType=learn").with(user(A.toString())))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/discovery?offset=1&limit=1").with(user(A.toString())))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(3)).andExpect(jsonPath("$.profiles.length()").value(1))
            .andExpect(jsonPath("$.profiles[0].userId").value(C.toString()));
        mvc.perform(get("/api/discovery?offset=100").with(user(A.toString())))
            .andExpect(status().isOk()).andExpect(jsonPath("$.profiles").isEmpty());
    }

    @Test void similarPeersInfluenceOnlyRecommendationsBeforeFilteringAndPaging() throws Exception {
        // C has 30 real overlapping minutes; B and the viewer only share a weekday.
        db.sql("update profiles set time_zone='UTC'").update();
        db.sql("insert into profile_available_slots(user_id,day_of_week,start_time,end_time) values (:a,1,time '09:00',time '09:30'),(:c,1,time '09:00',time '09:30')")
            .param("a",A).param("c",C).update();
        // Two Guitar teachers, with C ahead on shared days. Only B also teaches Piano.
        db.sql("delete from user_skills where user_id=:b and skill_id=1").param("b", B).update();
        db.sql("insert into user_skills values (:b,21,'teach'), (:b,21,'learn'), (:b,20,'learn')")
            .param("b", B).update();
        assertThat(service.browse(A,null,null,null,true,0,20).profiles())
            .extracting(DiscoveryService.Person::userId).containsExactly(C,B);

        // D has no public weekdays, so their Piano preference comes from outside the filtered page.
        db.sql("delete from user_skills where user_id=:d").param("d", D).update();
        db.sql("insert into user_skills values (:d,20,'teach'), (:d,21,'learn')").param("d", D).update();
        String filter = "/api/discovery?skillId=20&skillType=teach&day=2&limit=1";
        // Teaching Guitar doesn't make D similar to A, who wants to learn it.
        mvc.perform(get(filter + "&recommended=true").with(user(A.toString())))
            .andExpect(status().isOk()).andExpect(jsonPath("$.profiles[0].userId").value(C.toString()));
        db.sql("update user_skills set skill_type='learn' where user_id=:d and skill_id=20").param("d", D).update();
        mvc.perform(get(filter + "&recommended=true").with(user(A.toString())))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(2))
            .andExpect(jsonPath("$.profiles[0].userId").value(B.toString()));
        mvc.perform(get(filter + "&recommended=true&offset=1").with(user(A.toString())))
            .andExpect(status().isOk()).andExpect(jsonPath("$.profiles[0].userId").value(C.toString()));
        mvc.perform(get(filter).with(user(A.toString())))
            .andExpect(status().isOk()).andExpect(jsonPath("$.profiles[0].userId").value(C.toString()));

        // Losing the peer signal restores the original order, even though B is also a similar user.
        db.sql("insert into blocked_users(blocker_id,blocked_id) values (:d,:a)").param("d", D).param("a", A).update();
        assertThat(service.browse(A,null,null,null,true,0,20).profiles())
            .extracting(DiscoveryService.Person::userId).containsExactly(C,B);
    }

    @Test void teacherOnlyCanManageRecentRequestsWithoutBrowseAccess() throws Exception {
        db.sql("update profiles set user_type='teacher' where user_id=:a").param("a", A).update();
        db.sql("insert into match_requests(sender_id,receiver_id,skill_id) values (:b,:a,1)")
            .param("a", A).param("b", B).update();
        mvc.perform(get("/api/discovery/"+B).with(user(A.toString()))).andExpect(status().isForbidden());
        db.sql("update profiles set username='Applicant' where user_id=:b").param("b", B).update();
        var incoming = "/api/discovery/incoming?sort=recent";
        for (String sort : List.of("recent", "best", "rating", "availability")) {
            mvc.perform(get("/api/discovery/incoming?sort="+sort).with(user(A.toString())))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].partner.username").isString())
                .andExpect(jsonPath("$[0].canAccept").value(true));
        }
        long requestId = db.sql("select request_id from match_requests where receiver_id=:a")
            .param("a", A).query(Long.class).single();
        mvc.perform(patch("/api/match-requests/"+requestId).with(user(A.toString())).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"Accepted\"}"))
            .andExpect(status().isOk());
        mvc.perform(get(incoming).with(user(A.toString())))
            .andExpect(jsonPath("$[0].request.status").value("Accepted"))
            .andExpect(jsonPath("$[0].canAccept").value(false));
    }

    @Test void requestSortKeepsAmbiguousReverseAndBlockedRowsVisible() throws Exception {
        db.sql("update profiles set user_type='both' where user_id=:a").param("a",A).update();
        db.sql("insert into user_skills values (:a,1,'learn'),(:b,1,'teach')").param("a",A).param("b",B).update();
        db.sql("insert into match_requests(sender_id,receiver_id,skill_id) values (:c,:a,20),(:b,:a,1),(:d,:a,21)")
            .param("a",A).param("b",B).param("c",C).param("d",D).update();
        db.sql("insert into blocked_users(blocker_id,blocked_id) values (:a,:d)").param("a",A).param("d",D).update();
        for(String sort:List.of("best","rating","availability")) {
            mvc.perform(get("/api/discovery/incoming?sort="+sort).with(user(A.toString())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].request.senderId").value(B.toString()))
                .andExpect(jsonPath("$[0].score.rating").value(.625))
                .andExpect(jsonPath("$[?(@.explanation == 'Incoming as learner' && @.canAccept == true)]").isNotEmpty())
                .andExpect(jsonPath("$[?(@.explanation == 'Currently ineligible' && @.canAccept == false)]").isNotEmpty());
        }
        mvc.perform(get("/api/discovery/incoming?sort=best&offset=1&limit=1").with(user(A.toString())))
            .andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/api/discovery/incoming?sort=best").with(user(B.toString())))
            .andExpect(jsonPath("$.length()").value(0));
    }

    @ParameterizedTest @ValueSource(booleans = {true, false})
    void teacherMinimumDisablesAcceptButAllowsDeclineInEitherDirection(boolean receiverTeaches) throws Exception {
        UUID teacher = receiverTeaches ? A : B;
        if (!receiverTeaches) {
            db.sql("delete from user_skills where skill_id=1").update();
            db.sql("insert into user_skills values (:a,1,'learn'),(:b,1,'teach')").param("a",A).param("b",B).update();
        }
        db.sql("update profiles set user_type='both', min_student_rating=4 where user_id=:teacher")
            .param("teacher", teacher).update();
        db.sql("insert into match_requests(sender_id,receiver_id,skill_id) values (:sender,:receiver,1)")
            .param("sender", B).param("receiver", A).update();
        var row = service.incoming(A, DiscoveryService.RequestSort.recent, java.time.LocalDate.of(2026,12,1),0,1).get(0);
        assertThat(row.canAccept()).isFalse();
        assertThat(row.explanation()).isEqualTo("Currently ineligible");
        String endpoint = "/api/match-requests/"+row.request().id();
        mvc.perform(patch(endpoint).with(user(A.toString())).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"Accepted\"}")).andExpect(status().isUnprocessableEntity());
        mvc.perform(patch(endpoint).with(user(A.toString())).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"Declined\"}")).andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("Declined"));
    }

    @Test void actualMinutesBreakAvailabilityCapTieWhileBestMatchKeepsRecentOrder() {
        db.sql("update profiles set time_zone='UTC'").update();
        db.sql("insert into user_skills values (:c,1,'learn')").param("c",C).update();
        db.sql("insert into profile_available_slots(user_id,day_of_week,start_time,end_time) values (:a,2,time '08:00',time '13:00'),(:b,2,time '08:00',time '11:00'),(:c,2,time '08:00',time '10:00')")
            .param("a",A).param("b",B).param("c",C).update();
        db.sql("insert into match_requests(sender_id,receiver_id,skill_id,created_at) values (:b,:a,1,timestamp '2026-01-01 09:00'),(:c,:a,1,timestamp '2026-01-02 09:00')")
            .param("a",A).param("b",B).param("c",C).update();
        var date=java.time.LocalDate.of(2026,12,1);
        var overlap=service.incoming(A,DiscoveryService.RequestSort.availability,date,0,2);
        assertThat(overlap).extracting(r->r.score().minutes()).containsExactly(180.0,120.0);
        assertThat(overlap).extracting(r->r.score().total()).containsExactly(.61875,.61875);
        for(var sort:List.of(DiscoveryService.RequestSort.best,DiscoveryService.RequestSort.recent))
            assertThat(service.incoming(A,sort,date,0,1).get(0).request().senderId()).isEqualTo(C);
    }

    @Test void unsavedSkillHasGuidanceAndCannotCreateAnIncompatibleRequest() throws Exception {
        db.sql("insert into user_skills values (:d,20,'teach')").param("d",D).update();
        mvc.perform(get("/api/discovery?recommended=true&skillId=21").with(user(A.toString())))
            .andExpect(jsonPath("$.profiles[0].userId").value(D.toString()))
            .andExpect(jsonPath("$.profiles[0].canLearn[0].skillId").value(20));
        mvc.perform(post("/api/match-requests").with(user(A.toString())).with(csrf()).contentType("application/json")
            .content("{\"receiverId\":\""+D+"\",\"skillId\":21}")).andExpect(status().isUnprocessableEntity());
    }

    @Test void privateDataNeverAppearsInPublicProfileOrBrowse() throws Exception {
        for (String path : List.of("/api/discovery", "/api/discovery/"+B)) {
            String body = mvc.perform(get(path).with(user(A.toString()))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
            assertThat(body).doesNotContain("private@example.com", "Private address", "startTime", "endTime", "slotId", "10:00", "dob", "phone", "email", "lastName");
        }
        mvc.perform(get("/api/discovery/"+B).with(user(A.toString())))
            .andExpect(jsonPath("$.availableDays[0]").value(2));
    }

    @ParameterizedTest @ValueSource(strings = {"inactive","incomplete","other-school","blocked-by-viewer","blocked-by-candidate"})
    void excludesIneligibleProfilesAndHidesTheirDetails(String reason) throws Exception {
        switch(reason) {
            case "inactive" -> db.sql("update profiles set account_status='deactivated' where user_id=:b").param("b",B).update();
            case "incomplete" -> db.sql("update profiles set onboarding_completed=false where user_id=:b").param("b",B).update();
            case "other-school" -> db.sql("update profiles set school_name='Other University' where user_id=:b").param("b",B).update();
            case "blocked-by-viewer" -> db.sql("insert into blocked_users(blocker_id,blocked_id) values (:a,:b)").param("a",A).param("b",B).update();
            case "blocked-by-candidate" -> db.sql("insert into blocked_users(blocker_id,blocked_id) values (:b,:a)").param("a",A).param("b",B).update();
        }
        assertThat(service.browse(A,null,null,null,false,0,20).profiles()).extracting(DiscoveryService.Person::userId).doesNotContain(A,B);
        mvc.perform(get("/api/discovery/"+B).with(user(A.toString()))).andExpect(status().isNotFound());
    }

    @ParameterizedTest @ValueSource(strings = {"account_status='deactivated'", "school_name='Unsupported'", "school_name=null", "user_type='teacher'"})
    void ineligibleViewersCannotDiscover(String update) throws Exception {
        db.sql("update profiles set "+update+" where user_id=:a").param("a",A).update();
        mvc.perform(get("/api/discovery").with(user(A.toString()))).andExpect(status().isForbidden());
    }

    @Test void viewerWithoutSchoolIsToldToOnboardAndTeachersAreToldWhy() throws Exception {
        db.sql("update profiles set school_name=null, onboarding_completed=false where user_id=:a").param("a",A).update();
        mvc.perform(get("/api/discovery").with(user(A.toString())))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("onboarding_required"));
        db.sql("update profiles set school_name='Demo University', user_type='teacher' where user_id=:a").param("a",A).update();
        mvc.perform(get("/api/discovery").with(user(A.toString())))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("teacher_cannot_browse"));
    }

    @ParameterizedTest @ValueSource(strings = {"student", "both"})
    void viewersWhoHaveNotFinishedOnboardingCanStillBrowse(String type) throws Exception {
        db.sql("update profiles set onboarding_completed=false, user_type=:t where user_id=:a").param("t",type).param("a",A).update();
        mvc.perform(get("/api/discovery").with(user(A.toString())))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(3));
    }

    @ParameterizedTest @ValueSource(strings = {"day=0","day=8","skillId=0","skillType=mentor","limit=101","limit=0","offset=-1"})
    void invalidFiltersAreRejected(String query) throws Exception {
        mvc.perform(get("/api/discovery?"+query).with(user(A.toString()))).andExpect(status().isBadRequest());
    }

    @Test void recommendationCanCreateMatchAndReportsPendingStatus() throws Exception {
        var candidate = service.profile(A,B);
        long skill = candidate.canLearn().get(0).skillId();
        mvc.perform(post("/api/match-requests").with(user(A.toString())).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content("{\"receiverId\":\""+B+"\",\"skillId\":"+skill+"}"))
            .andExpect(status().isCreated());
        assertThat(service.profile(A,B).matchStatus()).isEqualTo("pending");
        mvc.perform(get("/api/discovery")).andExpect(status().isUnauthorized());
    }

    @Test void datedWindowCombinesRolesOverlapsAndPaginationAcrossMidnight() throws Exception {
        db.sql("update profiles set time_zone='America/Chicago' where user_id in (:ids)").param("ids", List.of(B,C,D)).update();
        db.sql("insert into profile_available_days values (:d,2)").param("d", D).update();
        db.sql("""
            insert into profile_available_slots(user_id,day_of_week,start_time,end_time) values
            (:b,2,time '10:40',time '11:15'), (:c,2,time '11:30',time '12:00'), (:d,2,time '10:45',time '12:00')
            """).param("b", B).param("c", C).param("d", D).update();
        // Wednesday in Tokyo is Tuesday 10:30–11:30 in Chicago. C only touches the end boundary.
        String timed = "/api/discovery?date=2026-12-02&startTime=01:30&endTime=02:30&timeZone=Asia/Tokyo";
        var page = mvc.perform(get(timed + "&skillId=20&skillType=teach").with(user(A.toString())))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.profiles[0].userId").value(B.toString())).andReturn();
        assertThat(page.getResponse().getContentAsString())
            .doesNotContain("startTime", "endTime", "slotId", "timeZone", "10:40");
        mvc.perform(get(timed + "&skillId=20&skillType=learn").with(user(A.toString())))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get(timed + "&offset=1&limit=1").with(user(A.toString())))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(2))
            .andExpect(jsonPath("$.profiles[0].userId").value(D.toString()));
        db.sql("insert into blocked_users(blocker_id,blocked_id) values (:b,:a)").param("a", A).param("b", B).update();
        mvc.perform(get(timed + "&recommended=true").with(user(A.toString())))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
    }

    @ParameterizedTest @ValueSource(strings = {"date=2026-12-01", "startTime=10:00", "timeZone=UTC",
        "date=2026-12-01&startTime=10:00&endTime=09:00&timeZone=UTC",
        "date=2026-12-01&startTime=10:00&endTime=10:00&timeZone=UTC",
        "date=2026-12-01&startTime=10:00&endTime=11:00&timeZone=Unknown/Zone",
        "day=2&date=2026-12-01&startTime=10:00&endTime=11:00&timeZone=UTC",
        "date=2026-03-08&startTime=02:10&endTime=02:50&timeZone=America/New_York"})
    void rejectsInvalidWindows(String query) throws Exception {
        mvc.perform(get("/api/discovery?" + query).with(user(A.toString()))).andExpect(status().isBadRequest());
    }

    @Test void missingOrInvalidSavedTimeZoneLeavesPublicWeekdaySearchAvailable() throws Exception {
        for (String zone : Arrays.asList(null, "not a zone")) {
            db.sql("update profiles set time_zone=:zone where user_id=:b").param("zone",zone).param("b",B).update();
            mvc.perform(get("/api/discovery?date=2026-12-01&startTime=10:00&endTime=11:00&timeZone=UTC").with(user(A.toString())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
            mvc.perform(get("/api/discovery?day=2").with(user(A.toString())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.profiles[0].userId").value(B.toString()));
        }
    }
}
