Sparkz
A web application that connects users based on the skills they want to teach and learn
## Git Workflow

* Do not push directly to `main`.
* Use a separate branch for each task.
* Open a Pull Request and get one approval before merging.
* Pull the latest changes and test before merging.
* Never commit passwords or API keys.

## Tech Stack
Backend: Java, Spring Boot
Database: Supabase
Frontend: HTML, CSS, Javascript
Authentication: Google account sign-in (OAuth 2.0)
Build Tool: Maven

## Getting Started

### Prerequisites
- **JDK 17+** (check your `pom.xml` for the exact Java version)
- **Maven** (or just use the included `./mvnw` wrapper, no install needed)
- **Git** to clone the repository
- **A Supabase account and project** (free tier works), for the database
- **A Google Cloud project with OAuth 2.0 credentials**, for Google sign-in
- **A modern web browser** (Chrome, Firefox, Edge, etc.)

## Project Structure
sparkz/
├── src/
│   ├── main/
│   │   ├── java/             # Backend source code (controllers, services, models)
│   │   └── resources/
│   │       ├── static/       # Frontend: HTML, CSS, JavaScript
│   │       └── application.properties   # App configuration
│   └── test/                 # Tests
├── .mvn/                     # Maven wrapper files
├── pom.xml                   # Maven dependencies and build config
├── mvnw / mvnw.cmd           # Maven wrapper scripts (Mac/Linux and Windows)
├── .gitignore                # Files excluded from Git
└── README.md                 # Project documentation

## Local Development Setup

The project includes a shared VS Code launch configuration for connecting Spring Boot to the Supabase PostgreSQL database.

### Setup

1. Clone the repository and open the project folder containing `pom.xml` in VS Code.
2. Install the **Extension Pack for Java**.
3. Copy `.env.example` and rename the copy to `.env`.
   - macOS/Linux: `cp .env.example .env`
   - Windows PowerShell: `Copy-Item .env.example .env`
4. Open `.env` and replace `YOUR_DATABASE_PASSWORD` with the database password shared privately by the team.
5. Open **Run and Debug** in VS Code.
6. Select **Run Sparkz** and click the green play button, or press `F5`.
7. Wait for `Started SparkzApplication`.
8. Open [http://localhost:8080/api/hello](http://localhost:8080/api/hello).

The `Run Sparkz` configuration loads the local `.env` file automatically. Each developer only needs to create `.env` once.

Never commit or share `.env`. If the database password changes, update the local `.env` file.

## Shared frontend layout (Issue #4)

All four pages (`/`, `/browse.html`, `/matches.html`, `/sessions.html`) and the Availability page supplied by #32 use `/sparkz-shell.js` and `/sparkz-theme.css` for one shared header, footer, brand theme, and account control. The primary tabs are Home, Browse, Match requests, and Sessions; only the active tab changes. The server-verified account control sits on the right, showing Login when signed out and a Profile menu after authentication is verified.

The root page keeps Issue #4's hero banner and three introduction cards. `/sparkz-layout.css` contains only home content styles, and the home page's Bootstrap stylesheet is separate from the shared navigation styles.

My profile opens the existing profile overview. Account settings remains disabled until implemented. Onboarding is shown only for an incomplete profile. Pages with `data-availability-page` on the body enable the implemented Manage availability link; otherwise, that link remains disabled.

Pages with `data-login-page` on the body use the independent `/login.html` page supplied by #32. Without that flag, the shell retains the existing unavailable/provider states and optional #5 provider hooks. The shared shell never simulates login or logout. See [shared navigation and auth integration](docs/shared-navigation.md) for the provider adapter and browser verification.

## Match requests

Issue #8 adds sending, incoming/outgoing requests, and accept/decline/cancel actions.
Choose a partner in Browse and click Connect: Match requests carries over the
person and skill, displays their name and school, and offers compatible skills
without asking users to enter IDs. Incoming/outgoing cards also show names.
See [local demo, API contract, and Supabase integration notes](docs/match-requests.md).

## Availability and discovery

PR #32's editor recovery, Login verification contract, and browser regression
instructions are in [the frontend guide](docs/pr32-frontend.md).

See [availability/discovery API contract and local testing](docs/availability-discovery.md)
for issues #16 and #7, including the #17 frontend integration contract and #8 match-request links.




# Google sign-in via Supabase Auth + Spring Boot

How it fits together:

1. The browser page (`login.html`) uses supabase-js to start Google sign-in.
2. Supabase Auth talks to Google, creates the user in `auth.users`, and returns the browser a session (a JWT).
3. A database trigger creates the matching `profiles` row (same `user_id`).
4. The page calls Spring with `Authorization: Bearer <JWT>`. Spring verifies the token using Supabase's public keys and loads the profile.

## 1. Google Cloud Console
Create an OAuth client ID (Web application). Authorized redirect URI:

    https://<project-ref>.supabase.co/auth/v1/callback

Note the client ID and secret.

## 2. Supabase dashboard
- **Authentication > Providers > Google**: enable it and paste the client ID and secret.
- **Authentication > URL Configuration**: add `http://localhost:8080/login.html` to Redirect URLs
  (and your deployed URL later).
- **Project Settings > JWT Keys**: make sure the project uses asymmetric signing keys (ES256/RS256).
  Spring verifies tokens through the JWKS endpoint, which is empty for legacy shared-secret (HS256) projects.

## 3. Database
Run `supabase-schema.sql` in the SQL Editor (read the STEP 0 check first).

## 4. Run
Get the URL and publishable key from Project Settings > API Keys (or the Connect dialog), and the
Session pooler details from Connect > Direct.

```bash
export SUPABASE_URL='https://<project-ref>.supabase.co'
export SUPABASE_PUBLISHABLE_KEY='sb_publishable_...'
export SUPABASE_DB_URL='jdbc:postgresql://<pooler-host>:5432/postgres?sslmode=require'
export SUPABASE_DB_USER='postgres.<project-ref>'
export SUPABASE_DB_PASSWORD='your-db-password'
./mvnw spring-boot:run
```
Open http://localhost:8080/login.html

For the isolated H2 demo profile, set `SUPABASE_URL` and
`SUPABASE_PUBLISHABLE_KEY`, then launch with
`./mvnw spring-boot:run -Dspring-boot.run.profiles=local`. The local profile
verifies Supabase Bearer tokens using the issuer derived from `SUPABASE_URL`
unless `SUPABASE_AUTH_ISSUER` is set explicitly. On first verified sign-in it
creates a profile in the in-memory H2 database so onboarding can continue; that
local profile is cleared when the app restarts. Use the default profile and the
database settings above when you want the app to use Supabase Postgres.

## Troubleshooting
- **"Database error saving new user"** on sign-in: the trigger failed (usually a NOT NULL column or constraint on `profiles`). Check Supabase Logs > Postgres.
- **401 from /api/me**: wrong `SUPABASE_URL`, or the project still uses a legacy HS256 secret.
- **404 from /api/me**: signed in but no `profiles` row. The trigger isn't installed, or another trigger is failing silently.
- **redirect_uri_mismatch** from Google: the Google console URI must be the Supabase `/auth/v1/callback` URL, not localhost.
- **Redirected but not signed in**: `http://localhost:8080/login.html` is missing from Supabase Redirect URLs.

## Learning session scheduling

See [session APIs and the local two-account demo](docs/learning-sessions.md) for
issue #18: proposing sessions from accepted matches, online/in-person details,
private lists, and accept/decline/cancel permissions.
Open `/sessions.html` or use **Schedule a session** on an accepted match request
to manage sessions through the responsive page.

The [Issue #72 presentation demo](demo/README.md) includes the skill catalog, deterministic fixtures, local login and reset instructions.
