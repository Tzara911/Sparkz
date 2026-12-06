# Basis Path Testing Report

## Scope and source

This report selects two implemented requirements from *IT 326 SRS Requirement-4.pdf*. Requirement wording below is transcribed from section 3.1, with formatting normalized. The implementation reviewed is the current `main`-based `fix/nullable-match-participants` worktree.

The repository has an existing `docs/` directory and no `doc/` directory. To avoid creating a documentation directory, this report is saved as `docs/Basis_Path_Testing.md`.

## Selected requirements and implementation

| SRS ID | Description | Corresponding implementation |
|---|---|---|
| 3.1.13 Send Match Request | A user sends another user a request to begin a teaching or learning relationship based on a skill match. The system creates a pending request and notifies the recipient. Precondition: neither user has blocked the other and no accepted or pending request exists in either direction. Postcondition: a pending request is created and appears in the recipient's list. | `MatchOperations.sendRequest(UUID sender, UUID recipient, long skill)`; compatibility and account checks delegate to `eligible(...)`; persistence uses `MatchStore.hasActive(...)` and `insert(...)`; notification uses `NotificationService.matchRequestChanged(...)`. |
| 3.1.14 Accept Match Request | The recipient accepts a pending request. The request status changes to Accepted. | `MatchOperations.acceptRequest(UUID user, long requestId)` delegates to `change(...)`, which loads the request, checks participant and recipient authorization, checks pending status and current eligibility, transitions status, and notifies the other participant. |

## CFG 1 — Send Match Request

The graph abstracts calls to eligibility, storage, and notification services as nodes. Each decision represents a branch in `sendRequest` or its eligibility helper. The eligibility helper has additional guard clauses summarized as one decision because they all terminate the request with an error.

```mermaid
flowchart TD
    A([Entry]) --> B{Sender is recipient?}
    B -- yes --> X([400 self request])
    B -- no --> C[Check accounts, school, blocks and skill compatibility]
    C --> D{Eligible?}
    D -- no --> Y([422 eligibility error])
    D -- yes --> E{Active request exists either direction?}
    E -- yes --> Z([409 conflict])
    E -- no --> F[Insert Pending request]
    F --> G[Notify recipient]
    G --> H([Return created request])
```

### Cyclomatic complexity

Using the decision-node method, with decisions `sender == recipient`, `eligible`, and `active request exists`:

- V(G) = D + 1 = 3 + 1 = 4
- Independent paths: 4

The eligibility decision combines several sequential guard checks in `eligible(...)`. Expanding those guards into separate CFG decisions would increase the method-level count; this report treats the eligibility operation as one externally meaningful branch.

### Independent paths and test mapping

| Path | Branch sequence | Existing unit/integration test and expected result |
|---|---|---|
| S1 | Self check yes | `MatchFlowTests.rejectsSelfUnknownAndIncompatibleSkill` — self request rejected with HTTP 400. |
| S2 | Not self; eligibility fails | `MatchFlowTests.rejectsSelfUnknownAndIncompatibleSkill`, `sameSkillWithSameRoleIsNotCompatible`, `rejectsIneligibleAccounts`, `rejectsUnsupportedSameSchool`, `blockedBothDirectionsAndRevalidatedOnAccept` — invalid account/school/block/skill rejected. |
| S3 | Eligible; active request exists | `MatchFlowTests.rejectsDuplicatesInBothDirections` and `existingAcceptedRowsPreventNewRequestsInEitherDirection` — HTTP 409 for pending or accepted request in either direction. |
| S4 | Eligible; no active request | `MatchFlowTests.sendListAndAccept` and `terminalStatesAndNewRequests` — request is created as Pending and appears in recipient incoming list. |

Notification delivery for the successful path is exercised by the request flow and notification tests; transaction rollback behavior is covered by the existing service transaction boundary.

## CFG 2 — Accept Match Request

```mermaid
flowchart TD
    A([Entry]) --> B[Load request by ID]
    B --> C{Request exists?}
    C -- no --> X([404])
    C -- yes --> D{Actor is participant?}
    D -- no --> Y([404])
    D -- yes --> E{Actor is receiver?}
    E -- no --> Z([403])
    E -- yes --> F{Status is Pending?}
    F -- no --> W([409])
    F -- yes --> G{Both participant IDs present?}
    G -- no --> U([422 unavailable participant])
    G -- yes --> H[Recheck account, school, block and skill eligibility]
    H --> I{Eligible?}
    I -- no --> V([422 eligibility error])
    I -- yes --> J[Transition to Accepted]
    J --> K{Transition won?}
    K -- no --> T([409 concurrent change])
    K -- yes --> L[Notify sender]
    L --> M([Return Accepted])
```

### Cyclomatic complexity

For `change(...)` when `next == Accepted`, count the binary decisions: request exists, actor is participant, actor is authorized receiver, request is pending, IDs are non-null, current eligibility, and transition succeeds.

- V(G) = D + 1 = 7 + 1 = 8
- Independent paths: 8

The helper `eligible(...)` contains multiple guard clauses (active/onboarded accounts, supported same school, blocks, compatible roles/skill, minimum rating). Those are represented by the single eligibility branch above. This is a focused basis for the acceptance orchestration, not a full method-level expansion of every helper.

### Independent paths and test mapping

| Path | Branch sequence | Existing unit/integration test and expected result |
|---|---|---|
| A1 | Request missing | `MatchFlowTests.rolesAndNonparticipantsCannotChangeRequests` — HTTP 404. |
| A2 | Request exists; actor is not a participant | `MatchFlowTests.rolesAndNonparticipantsCannotChangeRequests` — request is hidden with HTTP 404. |
| A3 | Participant is sender rather than receiver | `MatchFlowTests.rolesAndNonparticipantsCannotChangeRequests` — HTTP 403 on accept. |
| A4 | Receiver acts after request is no longer Pending | `MatchFlowTests.sendListAndAccept`, `terminalStatesAndNewRequests` — HTTP 409. |
| A5 | Receiver; Pending; a participant is unavailable | `DiscoveryTests.deletedParticipantsRemainVisibleAndOnlyTheirSurvivingParticipantCanCloseRequests` — HTTP 422; orphan remains closable by its surviving participant with the permitted terminal action. |
| A6 | Receiver; Pending; current eligibility fails | `MatchFlowTests.blockedBothDirectionsAndRevalidatedOnAccept`, `rejectsIneligibleAccounts`, `rejectsUnsupportedSameSchool`, `sameSkillWithSameRoleIsNotCompatible` — HTTP 422. |
| A7 | Eligible; another concurrent transition wins | `MatchFlowTests.concurrentAcceptAndCancelHaveOnlyOneWinner` — only one transition succeeds; loser receives conflict. |
| A8 | Eligible; transition succeeds | `MatchFlowTests.sendListAndAccept`, `requestsCreatedWithDatabaseDefaultsCanBeReadAndAccepted` — HTTP 200 and stored status Accepted. |

## Actual test results

Command run against the current worktree:

```text
/tmp/smart-mvn -Dtest=MatchFlowTests test
Tests run: 21, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

The nullable-participant path was also exercised by the existing `DiscoveryTests.deletedParticipantsRemainVisibleAndOnlyTheirSurvivingParticipantCanCloseRequests` test in the full test run for this worktree: 256 tests, 0 failures, 0 errors, 17 skipped. The 17 skipped tests are opt-in PostgreSQL tests when no external PostgreSQL test URL is configured.

## Coverage notes

No new tests were necessary for these two requirements. Existing tests cover the independent paths listed above. The SRS language says successful acceptance adds the match to both users' match lists; the implementation models this as the accepted request being available in both participant-scoped request lists. The report describes the implemented request workflow and does not infer additional behavior beyond tested endpoints.
