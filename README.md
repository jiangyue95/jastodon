# Jastodon

A single-user, federated server compatible with Mastodon, written in Java 21 and Spring Boot 4. It implements the public protocols Mastodon servers use to talk to each other (ActivityPub, WebFinger and HTTP Signatures), so real Mastodon accounts can find it, follow it and receive its posts, and it can follow them back.

It runs in production at **https://jastodon.yuejiang.net** as the account **`@yue@jastodon.yuejiang.net`**. The web page is for the owner only (GitHub login restricted to my account); everything other servers need is public.

## See it working

You don't need to trust this README. There are three ways to check.

**1. From any Mastodon account.** Search for `@yue@jastodon.yuejiang.net`. Your server resolves the account through WebFinger and fetches its profile, including the avatar. Follow it, and new posts are delivered to your home timeline. Mastodon doesn't backfill older posts from a remote server, so posts published before anyone on your server followed the account only show up on servers where it already has followers.

**2. With `curl`, no account needed.** These are the documents other servers read:

```bash
# WebFinger: turns the handle into the actor's URL
curl 'https://jastodon.yuejiang.net/.well-known/webfinger?resource=acct:yue@jastodon.yuejiang.net'

# The actor: profile, inbox, outbox, avatar and the public key that verifies its signatures
curl -H 'Accept: application/activity+json' https://jastodon.yuejiang.net/users/yue

# The outbox: every post, wrapped in the Create activity that was delivered to followers
curl -H 'Accept: application/activity+json' https://jastodon.yuejiang.net/users/yue/outbox
```

**3. The owner's page.** The home timeline mixes my own notes with posts from accounts I follow on other servers. Remote posts are HTML from servers I don't control; they are sanitised on the server and shown behind their content warnings.

![The home timeline](docs/images/home-timeline.png)

## How it fits together

```mermaid
flowchart LR
    subgraph callers["Calling Jastodon"]
        owner["Owner's browser"]
        remoteIn["Other servers<br/>read documents,<br/>POST signed activities"]
    end

    subgraph host["EC2 host, Docker Compose"]
        caddy["Caddy<br/>TLS, static page, CSP"]
        subgraph app["Spring Boot app"]
            api["Owner API<br/>session + CSRF"]
            docs["Public documents<br/>WebFinger, actor,<br/>outbox, notes"]
            inbox["Inbox<br/>verifies HTTP Signatures"]
            worker["Delivery worker<br/>signed POST, retries"]
            fetch["Outgoing GETs<br/>SSRF guard,<br/>actors fetched signed"]
        end
        db[("PostgreSQL")]
    end

    subgraph called["Called by Jastodon"]
        remoteOut["Other servers<br/>inboxes, actors, WebFinger"]
        github["GitHub OAuth"]
        s3[("S3, private bucket")]
        cdn["CloudFront<br/>serves avatars"]
    end

    owner -->|HTTPS| caddy
    remoteIn -->|HTTPS| caddy
    caddy --> api
    caddy --> docs
    caddy --> inbox
    api --> db
    docs --> db
    inbox --> db
    worker --> db
    inbox --> fetch
    api --> fetch
    worker -->|signed POST| remoteOut
    fetch -->|"WebFinger, actors, keys"| remoteOut
    api -. login .-> github
    api -->|avatar upload| s3
    cdn -->|origin access control| s3
```

## A remote follow, end to end

```mermaid
sequenceDiagram
    autonumber
    actor Owner
    participant J as Jastodon
    participant DB as PostgreSQL
    participant M as Remote server

    Owner->>J: look up alice@remote.example
    J->>M: WebFinger: handle to actor URL
    J->>M: signed GET of the actor
    J->>DB: upsert the remote account
    Owner->>J: PUT /following/{id}
    J->>DB: one transaction: follow PENDING + queued Follow
    J-->>Owner: 201, PENDING
    J->>M: worker: signed POST of the Follow
    Note over J,M: retried with backoff for up to about two days on server errors, rate limits and network errors
    M->>J: signed POST of Accept(Follow)
    J->>M: signed GET of the sender's key, then verify
    J->>DB: follow ACCEPTED, matched by our Follow id and the signer
    M->>J: signed POST of Create(Note)
    J->>J: verify, then check host, author, public, not a reply, followed
    J->>DB: store the HTML as received
    Owner->>J: GET /timelines/home
    J-->>Owner: notes, remote HTML sanitised on the way out
```

## Engineering highlights

Each of these was a decision with a trade-off. The pull requests hold the full reasoning, the tests and how they were checked against real servers.

### HTTP Signatures in both directions

**Problem.** Servers trust each other only through signatures: every activity in my inbox must prove which actor sent it, and some servers refuse to serve anything to a request that isn't signed.

**Choice.** Outgoing requests are signed with the actor's RSA key (draft-cavage, `rsa-sha256`). Incoming ones are verified before the body is parsed: the required headers are covered, the `Date` is within an hour, the `Digest` matches the exact body bytes, the key's owner is on the same host as the key, and that owner is the activity's actor. Signed GETs came later: mastodon.social answered my unsigned profile fetch with `401` in production.

**Proof.** The tests sign hand-written signing strings with a test key instead of round-tripping through my own signer, so both sides are checked against the spec rather than against each other. After the change, the same production lookup on mastodon.social returned `200`. ([#13](https://github.com/jiangyue95/jastodon/pull/13), [#14](https://github.com/jiangyue95/jastodon/pull/14), [#65](https://github.com/jiangyue95/jastodon/pull/65), [#66](https://github.com/jiangyue95/jastodon/pull/66), [#67](https://github.com/jiangyue95/jastodon/pull/67))

### A transactional outbox with at-least-once delivery

**Problem.** A new follower, a post or a follow request changes my database and must also reach another server. If the write commits and the send is lost (or the other way round), the two servers disagree for good.

**Choice.** The message to send is a row in a `deliveries` table, written in the same transaction as the change that caused it. A worker sends due deliveries with signed POSTs and retries with doubling delays for about two days. Server errors, `429` and network failures are retried; most other `4xx` give up, following Mastodon's rules. Activity ids are fixed before the first attempt, so a retry is the same activity. On the receiving side, followers are upserted and a post that is already stored is ignored, so a redelivery doesn't create duplicates.

**Proof.** Rollback tests make each of the two writes fail in turn, so the test can't pass just because the code happens to write in a lucky order. A delivery that keeps throwing doesn't block the ones behind it. The production deliveries I checked, to mastodon.social and o3o.ca, were accepted on the first attempt. ([#23](https://github.com/jiangyue95/jastodon/pull/23), [#24](https://github.com/jiangyue95/jastodon/pull/24), [#25](https://github.com/jiangyue95/jastodon/pull/25), [#32](https://github.com/jiangyue95/jastodon/pull/32))

### A Delete that arrives before its Create

**Problem.** Delivery order isn't guaranteed. If a `Delete` overtakes the `Create` it deletes, the post is stored afterwards and comes back from the dead.

**Choice.** A `Delete` from the post's author leaves a tombstone, keyed by the post's id and its author, and a later `Create` with that id is ignored. Both handlers first lock the author's account row (`SELECT ... FOR UPDATE`), so a `Create` and a `Delete` from the same author can't interleave, while different authors don't wait for each other. Only the author's own tombstone blocks a post, which is stricter than Mastodon.

**Proof.** A concurrency test pauses a `Delete` in the middle of its transaction and shows that a `Create` of the same post waits, then gets "deleted" once the `Delete` commits. ([#86](https://github.com/jiangyue95/jastodon/pull/86), [#87](https://github.com/jiangyue95/jastodon/pull/87))

### Three layers against untrusted HTML

**Problem.** Posts from other servers are HTML written by people I don't know, and the page has to render it.

**Choice.** Remote HTML is stored as received and sanitised every time it leaves the server, with the OWASP Java HTML Sanitizer and an allowlist taken from Mastodon's. A sanitiser fix then protects every stored post at once. Links must be absolute `http(s)` URLs. Remote note ids must be `https`: while designing the page I found that `javascript://host/%0aalert(1)` passes a host check and could have become a link. The page itself has a Content-Security-Policy without inline scripts, first deployed in report-only mode and enforced after a clean walk through every page.

**Proof.** 41 sanitiser test cases, 17 of them attacks, with exact expected output. Real Mastodon posts (mentions, hashtags, shortened links, content warnings) render correctly in production, and an injected inline script is blocked. ([#81](https://github.com/jiangyue95/jastodon/pull/81), [#84](https://github.com/jiangyue95/jastodon/pull/84), [#91](https://github.com/jiangyue95/jastodon/pull/91), [#92](https://github.com/jiangyue95/jastodon/pull/92))

### Fetching URLs that strangers give me

**Problem.** Federation means fetching URLs that other servers choose: key ids, actor documents, inboxes. Without care that is server-side request forgery, for example into the cloud metadata service that hands out credentials.

**Choice.** Every outgoing federation request goes through one client that allows only `https` on port 443, rejects user info, resolves the host and refuses any internal address (loopback, private, link-local, carrier-grade NAT, unique local, multicast), and never follows redirects. On the host, the instance requires IMDSv2 with a hop limit of 1 and has no IAM role at all.

**Proof.** 27 test cases on address ranges and their edges, including a host that resolves to one public and one private address. From inside the production container, the metadata token request gets no answer and a plain metadata GET gets `401`. The code doesn't stop DNS rebinding (the HTTP client resolves the name again); that gap is covered by the host settings, not by the code. ([#15](https://github.com/jiangyue95/jastodon/pull/15), [#16](https://github.com/jiangyue95/jastodon/pull/16))

### Keyset paging, measured

**Problem.** `OFFSET` paging remembers a count: when a note is inserted or deleted at the top, the next page repeats one note or skips one. It also reads and throws away every skipped row.

**Choice.** Pages are cut by a keyset cursor on `(published, id)`, newest first, with the id breaking ties. The client gets the cursor as an opaque string, and the server fetches one row more than a page to know whether a next page exists. An index on `(published DESC, id DESC)` came in its own pull request, after the feature.

**Proof.** Tests cover ties at the same instant and a cursor whose note was deleted. On 100,000 generated rows, a page 50,000 rows deep took 15.7 ms with `OFFSET` and 0.5 ms with the cursor (4 buffers instead of 666), and the first page went from 22.9 ms without the index to 0.5 ms with it. At today's size the index isn't needed; it was built and measured to learn how it behaves. ([#55](https://github.com/jiangyue95/jastodon/pull/55), [#56](https://github.com/jiangyue95/jastodon/pull/56), [#57](https://github.com/jiangyue95/jastodon/pull/57), [#59](https://github.com/jiangyue95/jastodon/pull/59))

## Testing

The backend has 673 tests. GitHub Actions runs `./mvnw -B verify` on every pull request and every push to `main`, and `main` only accepts a pull request once that check passes.

- **A real database.** Integration tests run against PostgreSQL 17 in Testcontainers, the same version as production, not an in-memory substitute. The code relies on PostgreSQL behaviour that a substitute would fake: row comparisons for paging, `ON CONFLICT` upserts, `SELECT ... FOR UPDATE`, and constraint names in error checks.
- **A real server where it matters.** Security rules and error responses are tested against the app on a random port, because MockMvc skips the servlet error dispatch. That is where an early bug hid: a `404` from a public endpoint became a redirect to the GitHub login.
- **Expected values written by hand.** A digest comes from `openssl dgst`, and outgoing JSON is compared whole with a document shaped like Mastodon's, never with a value computed by the code under test.
- **Broken on purpose.** A test is first seen failing, then I break the code in the way a real bug would and check that the right test fails, with the right message. This found weak tests more than once. Removing signature verification failed only the tampered-body test, so a forged-signature test was added. A JSON check written as `doesNotExist()` still passed when the field was present with a `null` value, so it was replaced by one that fails.
- **Real servers before merging.** When a change depends on something the tests can't reach (another server's behaviour, real cloud credentials, the reverse proxy), the branch is deployed and checked in production before the pull request is merged, and the pull request says what was checked.

Not everything is covered. Not every pull request went through the breakage experiments, and the frontend is only linted and type-checked in CI; it has no tests yet.

## Tech stack

- **Backend:** Java 21, Spring Boot 4.1 (Spring MVC, Spring Security 7 with GitHub OAuth2 login), `JdbcClient` with hand-written SQL, Flyway migrations, PostgreSQL 17. Jackson 3, the AWS SDK for S3, the OWASP Java HTML Sanitizer.
- **Tests:** JUnit 5, AssertJ, Mockito, Testcontainers.
- **Frontend:** React 19, TypeScript, Vite and React Router, in a separate repository: [jastodon-frontend](https://github.com/jiangyue95/jastodon-frontend).
- **Production:** one EC2 instance running Docker Compose (the app, PostgreSQL, and Caddy for TLS and the static page), S3 and CloudFront for avatars, GitHub Actions for CI.

## Running it locally

You need JDK 21 and Docker.

```bash
# Tests: Docker is enough. They start their own PostgreSQL and generate their own key.
./mvnw -B verify
```

To run the app:

1. Create a GitHub OAuth App with the callback URL `http://localhost:8080/login/oauth2/code/github`.
2. Generate the actor's private key. `secrets/` is ignored by git.

   ```bash
   mkdir -p secrets
   openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out secrets/actor-private-key.pem
   chmod 600 secrets/actor-private-key.pem
   ```

3. Start it. Spring Boot starts the PostgreSQL container from `compose.yaml` itself.

   ```bash
   GITHUB_CLIENT_ID=... \
   GITHUB_CLIENT_SECRET=... \
   JASTODON_OWNER_GITHUBID=<your numeric GitHub id> \
   JASTODON_DELIVERY_ENABLED=false \
   ./mvnw spring-boot:run
   ```

Only the GitHub account with that id can log in. With delivery switched off, follows and posts are queued but never sent to real servers. Other servers can't reach `localhost`, so federating needs a public HTTPS domain. Avatar uploads need an S3 bucket; without one the app starts and an upload answers `503`. The page itself is in the frontend repository: run its Vite dev server, which forwards API calls to port 8080. Login ends on port 8080, which has no page in development (a `404`); the session is then valid on the Vite page too.

**Production** uses `compose.production.yaml`. It reads its settings from a `.env` file next to it (database password, OAuth credentials, domain, the frontend's `dist` folder and the S3 settings) and fails before starting any container if one is missing. The private key is mounted as a Compose secret; the app runs as uid 10001, which must be able to read it.

```bash
docker compose -f compose.production.yaml up -d --build
```

## Scope and limitations

Jastodon covers one complete path through federation rather than Mastodon's whole feature set.

**What it does.** Other servers can find the account, follow and unfollow it, and receive its posts and avatar changes. From the page I can post text notes, change the avatar, look up an account on another server, follow and unfollow it, and read a home timeline that mixes my notes with the public posts of the accounts I follow. Remote posts that are deleted disappear, and profile changes from followed accounts are picked up.

**What it deliberately doesn't do.**

- **One user.** Only the owner can log in. Turning it into a multi-user server needs its own design (sign-up, a key per account, permissions per account).
- **No Mastodon client API.** Mastodon apps need `/api/v1` and OAuth tokens, which this server doesn't offer; the only client is its own page.
- **Text posts only.** No images or video in posts, no boosts, likes, polls, notifications or edits. Incoming replies are ignored, and I can't reply. Incoming posts are kept only if they are public. My own posts are always public and can't be deleted yet.
- **No history.** Following an account shows its posts from then on, never its older ones.
- **Every follower is accepted.** There is no locked account that approves followers by hand.

**Known gaps.**

- Signatures follow the older draft-cavage scheme. Servers that only use RFC 9421 signatures can't talk to it yet, and a sender's key is fetched again for every incoming activity instead of being cached.
- The actor and the notes have no HTML pages. A browser that opens them, for example through a mention link on another server, gets JSON.
- Remote avatars are loaded from the other server rather than copied, and new remote posts appear only after a reload.
- It runs on a single instance. Backups are daily volume snapshots, and a restore has never been tested.

## How this was built

I built Jastodon with Claude, Anthropic's AI assistant, as a tutor and reviewer. For each design decision it laid out the options, usually with how Mastodon solves the same problem, and I chose. I wrote the code myself at first; later, for repetitive parts, Claude wrote code that I typed in and reviewed. Many tests started from Claude's drafts. I ran every test, breakage experiment and production check myself. Each pull request description says how its code was written, and Claude drafted those descriptions and this README.
