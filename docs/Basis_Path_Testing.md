# Sparkz basis path testing

The requirement IDs and descriptions below follow section 3.1 of *IT 326 SRS Requirement-4.pdf*. Each analysis covers one complete production method used by the requirement. The tests instantiate Java objects and assert results directly with JUnit and AssertJ. They require no Spring context, network or database.

Each graph has one entry and one exit. For normal execution on valid inputs, cyclomatic complexity is **V(G) = E − N + 2**. Each ternary expression is a decision, and each evaluated operand of a short-circuit conjunction has its own decision node. Library calls are atomic at the boundary of the method being tested. A test method can exercise several independent paths through separate calls.

## SRS 3.1.12 — Generate Match Recommendations

The system ranks eligible profiles using collaborative recommendations based on the user's skills and preferences. The unit under test is the scoring step, [HybridRanking.score](../src/main/java/com/sparkz/sparkz/discovery/HybridRanking.java). It combines directional skill coverage, role-specific rating, overlapping minutes and peer votes into a weighted total. The caller supplies weights and the peer-vote component.

~~~mermaid
flowchart TD
    A([Entry]) --> B{goals == 0?}
    B -->|yes| C[s = 0]
    B -->|no| D[s = matched / goals]
    C --> E{count == 0?}
    D --> E
    E -->|yes| F[adjusted = prior]
    E -->|no| G[Calculate weighted posterior mean]
    F --> H[Normalize adjusted rating to r]
    G --> H
    H --> I{minutes == null?}
    I -->|yes| J[a = 0]
    I -->|no| K[a = min of 1 and minutes / target]
    J --> L([Return components and weighted total])
    K --> L
~~~

**Complexity:** 14 edges − 12 nodes + 2 = **4**, also three decisions + 1. In the order below each path adds a previously unused edge. For R2 it is E→F, for R3 it is B→C, and for R4 it is I→J.

All four calls occur in [HybridRankingTests.contributionsAndSensitivity](../src/test/java/com/sparkz/sparkz/discovery/HybridRankingTests.java). The fixture uses prior 3.5, prior mass 5 and a 120-minute overlap target. Every call below uses zero peer votes.

| Path | Full node sequence | Input (weights, matched/goals, reviews, minutes) | Assertion exercised |
|---|---|---|---|
| R1 | A B D E G H I K L | Student, 1/1, five reviews averaging 5, 60 | Rating = 0.8125 and total ≈ 0.734375 |
| R2 | A B D E F H I K L | Student, 1/1, unrated, 90 | Total ≈ 0.71875 |
| R3 | A B C E F H I K L | Teacher, 0/0, unrated, 240 | Availability component = 1 |
| R4 | A B C E F H I J L | Teacher, 0/0, unrated, missing minutes | Total = 0.35 × 0.625 |

## SRS 3.1.20 — Filter Profiles by Availability

A user selects a day and time range. Browse returns eligible profiles whose saved availability overlaps that range, accounting for time zones. The tested decision is [AvailabilityWindow.LocalRange.overlaps](../src/main/java/com/sparkz/sparkz/discovery/AvailabilityWindow.java). After conversion into the profile's local time, this method selects the next matching weekday on or after the range start and checks for a positive-duration intersection. Intervals touching at a single endpoint fail the strict comparison.

~~~mermaid
flowchart TD
    A([Entry]) --> B[Resolve the date for the requested weekday]
    B --> C{Slot starts before range end?}
    C -->|no| F[Return false]
    C -->|yes| D{Slot ends after range start?}
    D -->|no| F
    D -->|yes| E[Return true]
    E --> G([Exit])
    F --> G
~~~

**Complexity:** 8 edges − 7 nodes + 2 = **3**, also two short-circuit decisions + 1. The false branch from C skips D. Paths T2 and T3 introduce distinct edges C→F and D→F.

The existing [AvailabilityWindowTests.repeatedViewerHourIncludesBothOccurrencesButNotTheTimeBetweenThem](../src/test/java/com/sparkz/sparkz/discovery/AvailabilityWindowTests.java) converts Sunday 01:15–01:45 in New York on November 1, 2026 into two UTC ranges during the fall clock change. Its positive assertions check both occurrences. Its negative assertion uses `noneMatch`, so the same gap slot is checked against **both** ranges.

| Path | Full node sequence | UTC range and candidate slot | Asserted outcome |
|---|---|---|---|
| T1 | A B C D E G | Range 05:15–05:45, slot 05:20–05:30 | Overlaps. The positive assertion also covers 06:20–06:30 inside the second occurrence. |
| T2 | A B C F G | Range 05:15–05:45, gap slot 05:45–06:15 | False. The slot starts exactly at the range end. |
| T3 | A B C D F G | Range 06:15–06:45, same gap slot 05:45–06:15 | False. The slot ends exactly at the range start. |

## Execution results

Run from the repository root with Java 17 and the Maven wrapper:

~~~sh
./mvnw '-Dtest=HybridRankingTests#contributionsAndSensitivity,AvailabilityWindowTests#repeatedViewerHourIncludesBothOccurrencesButNotTheTimeBetweenThem' test
~~~

| JUnit test method | Executed | Passed | Failures | Errors | Skipped |
|---|---:|---:|---:|---:|---:|
| contributionsAndSensitivity | 1 | 1 | 0 | 0 | 0 |
| repeatedViewerHourIncludesBothOccurrencesButNotTheTimeBetweenThem | 1 | 1 | 0 | 0 | 0 |
| **Total** | **2** | **2** | **0** | **0** | **0** |

The targeted Maven run completed with **BUILD SUCCESS**. Inputs and assertions from these two existing methods account for all seven basis paths above. The path mapping follows the source conditions and test inputs. The reported counts are JUnit executions.
