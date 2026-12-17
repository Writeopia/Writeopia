# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Overview

Writeopia is both a **text editor application** (desktop, mobile, web) and a **multiplatform SDK** for rich text editing. The SDK is published to Maven Central under the MIT license (`io.writeopia:*`), while the application is a complete offline-first editor with AI integration.

**Current SDK Version**: 0.14.0
**Current App Version**: 0.58.0

## Architecture

This is a **Kotlin Multiplatform (KMP)** project using **Compose Multiplatform** for UI across all platforms.

### High-Level Module Structure

```
Writeopia/
├── SDK Layer (published to Maven Central)
│   ├── writeopia_models/          # Core data models
│   ├── writeopia/                 # Core SDK business logic
│   ├── writeopia_ui/              # UI components (Compose Multiplatform)
│   └── plugins/                   # Pluggable implementations
│       ├── writeopia_persistence_core      # Persistence interfaces
│       ├── writeopia_persistence_room      # Android Room impl
│       ├── writeopia_persistence_sqldelight # Desktop/Web/iOS SQLDelight impl
│       ├── writeopia_serialization         # JSON serialization
│       ├── writeopia_network               # Ktor HTTP client
│       ├── writeopia_export                # Export functionality
│       └── writeopia_import_document       # Import functionality
│
├── Application Layer (not published)
│   ├── composeApp/                # Main KMP app (Desktop, Android, iOS)
│   ├── androidApp/                # Android-specific entry point
│   ├── web/                       # Web app (JS/WASM)
│   ├── core/                      # 22 core app modules
│   │   ├── persistence_bridge     # Platform-agnostic persistence
│   │   ├── auth_core              # Authentication
│   │   ├── genai                  # AI integration
│   │   ├── local_ai               # Ollama/local AI support
│   │   ├── documents              # Document management
│   │   ├── connection             # Network/sync
│   │   ├── common_ui              # Shared UI components
│   │   ├── theme                  # Design system
│   │   ├── navigation             # Navigation
│   │   └── ...
│   └── features/                  # Feature modules
│       ├── editor                 # Text editor UI
│       ├── auth                   # Auth screens
│       ├── account                # Account management
│       ├── search                 # Search functionality
│       ├── note_menu              # Document list
│       ├── documents_graph        # Graph visualization
│       ├── drawing                # Drawing tools
│       └── ...
│
└── Backend Layer (JVM only)
    ├── gateway/                   # API gateway (Ktor)
    ├── core/                      # Shared backend services
    │   ├── auth                   # Auth service
    │   ├── database               # SQLDelight + PostgreSQL
    │   ├── ai                     # AI orchestration
    │   ├── genai_service          # Google GenAI integration
    │   └── ...
    └── micro/                     # Independent microservices
        ├── auth                   # Auth microservice
        ├── documents              # Documents microservice
        ├── ai                     # AI microservice
        ├── export                 # Export microservice
        └── media                  # Media/file microservice
```

### Key Architectural Patterns

**Plugin Architecture**: Persistence, network, and serialization are pluggable with platform-specific implementations (Room for Android, SQLDelight for Desktop/Web/iOS).

**Persistence Bridge**: `application/core/persistence_bridge` abstracts platform differences, routing to Room on Android and SQLDelight elsewhere.

**Feature Modules**: Each feature (editor, auth, search) is an independent module with minimal coupling.

**Microservices Backend**: Gateway orchestrates independent microservices (Auth, Documents, AI, Export, Media) that can be deployed and scaled separately.

**Offline-First**: Documents are cached locally and synced when connected. Real-time sync uses WebSockets.

## Technology Stack

- **Language**: Kotlin 2.4.10
- **JVM Target**: Java 21
- **UI**: Compose Multiplatform 1.11.1, Material Design 3
- **Persistence**: SQLDelight 2.3.2 (JVM/WASM/iOS), Room 2.8.4 (Android), PostgreSQL (backend)
- **Networking**: Ktor 3.5.2 (client & server), WebSockets for real-time sync
- **AI/ML**: Google GenAI 1.70.0 (Gemini API), Ollama (local LLM)
- **Serialization**: kotlinx.serialization 1.11.0
- **Image Loading**: Coil 3.5.0
- **Testing**: kotlin-test (multiplatform), embedded PostgreSQL (backend tests)
- **Code Style**: KTlint 14.2.0
- **Documentation**: Dokka 2.2.0

### Platform Targets

**SDK** (`writeopia_*`): JVM, JS, WASM, iOS (arm64 + simulator), Android
**Application** (`composeApp`): JVM (desktop), Android, iOS
**Backend** (`backend/**`): JVM only

## Build & Development Commands

### Running the Application

**Desktop app**:
```bash
./gradlew application:composeApp:run
```

**Web app**:
```bash
./gradlew jsBrowserRun
```

**Android app**: Open project in Android Studio and run `androidApp` configuration.

### Testing

**Run all JVM tests** (most common):
```bash
./gradlew jvmTest
```

**Run all tests across all platforms** (JVM, JS, iOS simulator):
```bash
./gradlew allTests
```

**Run tests for specific modules**:
```bash
./gradlew :writeopia:jvmTest
./gradlew :application:features:editor:jvmTest
```

**JavaScript/Browser tests**:
```bash
./gradlew jsBrowserTest
```

**iOS simulator tests**:
```bash
./gradlew iosSimulatorArm64Test
```

**Run a single test** (example):
```bash
./gradlew :writeopia:jvmTest --tests "io.writeopia.normalization.merge.steps.StepToGroupMergerTest"
```

**Android instrumentation tests** (requires connected device/emulator):
```bash
./gradlew connectedAndroidTest
```

### Code Quality

**Run ktlint checks**:
```bash
./gradlew ktlintCheck
```

**Format code with ktlint**:
```bash
./gradlew ktlintFormat
```

### Backend Development

**Start local PostgreSQL** (Docker):
```bash
cd docker/postgres
docker-compose up -d
```

**Run backend gateway locally** (from `backend/gateway`):
```bash
./gradlew run
```

**Run specific microservice** (example: documents):
```bash
./gradlew :backend:micro:documents:run
```

### Building

**Build desktop distribution**:
```bash
./gradlew :application:composeApp:packageDistributionForCurrentOS
```

**Build Android APK**:
```bash
./gradlew :application:androidApp:assembleDebug
```

**Publish SDK to Maven Local** (for testing):
```bash
./gradlew publishToMavenLocal
```

## Document Format

Writeopia uses a custom JSON format for documents (`.wrdoc.json` files). Each document contains an array of `StoryStep` objects representing content blocks.

### StoryStep Types

Common types used in document content:
- `title` (number: 11) - Document title (first element). Its `decoration.backgroundColor` colors the header; its `url` holds an AI-generated header image (CDN), which takes the place of the color
- `message` (number: 0) - Regular paragraph
- `unordered_list_item` (number: 16) - Bullet point
- `check_item` (number: 10) - Checkbox with `checked` field
- `code_block` (number: 23) - Code block
- `document_link` (number: 20) - Link to another document
- `document_card` (number: 26) - Link to another document drawn as a card (title + first 2 lines); same `documentLink` data as `document_link`
- `image` (number: 2) - Image with `url` or `path`
- `divider` (number: 21) - Horizontal divider
- `link_card` (number: 24) - Card for a pasted web address: `url` holds the address, `text` the AI description
- `space` (number: 7) - Empty space

### Text Formatting

**Tags** (block-level): `H1`, `H2`, `H3`, `H4`, `CODE_BLOCK`, `HIGH_LIGHT_BLOCK`, `COLLAPSED`

**Spans** (inline, character ranges): `BOLD`, `ITALIC`, `UNDERLINE`, `HIGHLIGHT`, `HIGHLIGHT_GREEN`, `HIGHLIGHT_RED`, `LINK`

Spans use `start` (inclusive) and `end` (exclusive) indices on the text. Links have an `extra` field for the URL.

See `CLAUDE_CODE_WRITEOPIA_MANUAL.md` for complete document format specification with examples.

## Key Development Patterns

### Persistence

**For platform-agnostic code**, use interfaces from `writeopia_persistence_core`:
- `DocumentRepository` - Document CRUD operations
- `WorkspaceRepository` - Workspace management
- `FolderRepository` - Folder operations

**Platform implementations** are injected via dependency injection:
- Android: Room implementation (`writeopia_persistence_room`)
- Desktop/Web/iOS: SQLDelight implementation (`writeopia_persistence_sqldelight`)

**In the application**, use the `persistence_bridge` module which automatically selects the correct implementation.

### Adding a New Feature Module

1. Create module in `application/features/your_feature`
2. Add to `settings.gradle.kts`: `include(":application:features:your_feature")`
3. Create `build.gradle.kts` with KMP setup
4. Depend on core modules as needed (`common_ui`, `theme`, `models`, etc.)
5. Export navigation routes in a dedicated file
6. Register routes in `application/composeApp` navigation graph

### Working with AI Features

**Local AI** (Ollama): Uses `application/core/local_ai` module with HTTP API to local Ollama server.

**Cloud AI** (Google GenAI): Uses `application/core/genai` module with Google Gemini API.

**Backend AI**: Microservice at `backend/micro/ai` orchestrates AI requests.

### Database Schema Changes

**SQLDelight** (used by most platforms):
1. Edit `.sq` files in `backend/core/database/src/main/sqldelight/`
2. Schema migrations are defined in the same `.sq` files
3. Run `./gradlew generateSqlDelightInterface` to regenerate Kotlin code

**Room** (Android only):
1. Edit entity classes in `application/core/persistence_room` or `plugins/writeopia_persistence_room`
2. Increment database version
3. Create migration in the Database class

## Testing Conventions

- Use `kotlin.test` for multiplatform tests (works across JVM, JS, Native)
- Place common tests in `src/commonTest/kotlin/`
- Platform-specific tests: `src/jvmTest/`, `src/androidTest/`, etc.
- Use `kotlinx.coroutines.test` for testing coroutines (`runTest` helper)
- Backend tests use embedded PostgreSQL for integration tests
- Mock repositories extend from interfaces in `writeopia_persistence_core`

## Important Notes

- **Never commit directly to `main`**: Create feature branches and open PRs
- **Multiplatform considerations**: When adding dependencies, check if they support all required targets (JVM, JS, WASM, iOS, Android)
- **Backend database**: Backend uses PostgreSQL, not SQLite. Schema is defined in SQLDelight for type safety.
- **Embeddings (pgvector)**: `document_embedding` and `folder_embedding` live outside the SQLDelight schema because its PostgreSQL dialect has no `vector` type. Their DDL is in `backend/core/embeddings/.../PgVectorEmbeddingStore.kt`, mirrored in `docker/postgres/init.sql` and in the production script in WriteopiaScripts2 (`db-migrations/document_embeddings/`). Local and CI Postgres use the `pgvector/pgvector` image; the embedded test Postgres has no pgvector, so service logic is tested with `InMemoryEmbeddingStore`.
- **Story step tombstones (partitioned table)**: `story_step_tombstone` is partitioned by month of deletion (`PARTITION BY RANGE`), which the SQLDelight dialect can't express, so it also lives outside the schema: DDL and queries in `backend/core/database/.../tombstone/StoryStepTombstoneStore.kt`, mirrored in `docker/postgres/init.sql` and in the production script in WriteopiaScripts2 (`db-migrations/story_step_tombstones/`). In production pg_partman makes the partitions (`2_partman.sql` there); without it (local Docker, tests) the store creates each month's partition on first use, never while a partition already covers the month or a default partition exists. Clients keep their own pending tombstones (`storyStepTombstoneEntity` / `STORY_STEP_TOMBSTONE_TABLE`) and send them before any content; `DocumentSyncService` is the per-step sync engine used by `FolderSync` and `WorkspaceSync`; the native iOS/macOS app mirrors it in `DocumentStepSync` (`iosAppNat/Packages/Core/Sources/WrData/Sync.swift`) with its own `story_step_tombstone` table, and the two must keep the same rules. Steps can reach the backend before their document (the editor sends them as they are typed), so every step sync carries the document's metadata (`StoryStepSyncRequest.document`, no content, no favorite; Swift `SyncAPI.syncSteps(document:)`) and the backend makes a missing document from it, in its folder (`DocumentsService.newDocumentForSteps`); it never changes a document it has. The documents service decodes with Ktor's `DefaultJson`, which refuses unknown keys: deploy it before any app that sends the field. A sync merges the listing it fetched before sending, so the documents it just sent keep their local metadata (`mergeReceivedDocuments(sentHere)`): otherwise a move or rename followed by typing was undone, the backend's copy being stamped later by the typing.
- **Story step full-text search (expression index)**: the global search of the apps finds words inside documents. On the backend it is PostgreSQL FTS over `story_step_entity.text` (`to_tsvector('simple', ...)`, every word required, matched by prefix) served by the expression GIN index `idx_story_step_text_fts`. The SQLDelight dialect only accepts `@@` against a tsvector column, so the index and the query live outside the schema: `backend/core/database/.../search/StoryStepSearchStore.kt` (+ `TsQuery`, which strips everything but letters and digits), mirrored in `docker/postgres/init.sql` and in the production script in WriteopiaScripts2 (`db-migrations/story_step_search/`, `CONCURRENTLY`, hand-run). The search route (`GET .../document/search?q=`) is unchanged: a document found by its words comes with the matching step as its only `content` (the snippet); a document found by title alone has no content. No new response field, because `writeopiaJson` only now ignores unknown keys and older clients would fail to decode one. In the Compose apps the local FTS4 table `storyStepEntityFts` answers the same query offline (`StoryStepFtsSqlDelightDao.searchContent`, `FtsQuery` builds the MATCH expression); the table is kept complete by triggers on `storyStepEntity` (`StoryStepEntityFts.sq`, migration `23.sqm` rebuilt it; `24.sqm` rebuilt it with `tokenize=unicode61` and `notindexed=` on the id, document id and position: FTS4 ignores FTS5's `UNINDEXED`), so nothing writes to it from Kotlin and no code path can leave it stale; Android has the same index in Room (`StoryStepFtsEntity` + `StoryStepFtsTriggers` in the persistence plugin, `MIGRATION_39_40`, the triggers re-created on every open by `FtsTriggersCallback` since Room creates tables but not triggers; the migration's create statement must be what Room generates, word for word, or the schema check fails), searched by `DocumentContentRoomSearch` (features/search androidMain); the backend and the local results are merged by id, the copy with a snippet winning (`mergeSearchItems`). Clicking a content match opens the editor with `?searchQuery=` and the in-document search active; the in-document matches are computed from the drawn steps (`NoteEditorKmpViewModel.findsOfSearch`), not from the FTS table, so they work on every platform. The native app mirrors it: `SearchTerms` (`WrModels`) is the one tokenizer (`matches` = word prefix like the FTS, `occurs`/`ranges` = anywhere in the text for the highlights), `LocalDocumentsRepository.search` uses it over `LIKE` (no FTS table there), `SyncedDocumentsRepository.searchAll` searches the device and the backend at once and merges them (`SearchResults.merged`: device first, backend additions, the copy with a matching prose step wins; one side failing leaves the other), `SearchDocumentRow` shows the snippet, `DocumentsRoute.document(searchQuery:)` opens `NoteEditorView(searchQuery:)`, and `WriteopiaStateManager.search` draws the highlight spans in `toDraw` only (never saved) with `ScrollRequest` bringing the active match into view. Cmd+F opens the global search only on the documents menu (`MacMainView`/`MainTabView` `searchShortcut`); the editor's own Cmd+F opens its find bar.
- **Document favorites**: a document's favorite is per user on the backend (`user_favorite_entity`, `POST .../document/{id}/favorite`, `GET .../user/favorites`), not the `favorite` column of the document (which only holds what the last client sent). Listings (`folder/diff`, `workspace/diff`, `contents`) set each document's favorite from the user's table. Clients keep the rules in step (`DocumentSyncService.receiveFavorites` and the Swift `SyncedDocumentsRepository.receiveFavorites`): a received document never changes the local favorite (the merge keeps the local one); a favorite changed locally is recorded as a `PendingFavorite` (`pendingFavoriteEntity` / `PENDING_FAVORITE_TABLE` / Swift `pending_favorite`, one row per document) and sent right away, and the record goes only once the backend has it; at sync the documents with a record keep their favorite and it is sent again, the backend wins for every other document, edited here or not (an edit says nothing about the favorite). Every metadata save must carry `favorite` (`OnUpdateDocumentTracker.metadataDocument`): the row is replaced whole, and a save without it unmarks the document, which then flickers back with the next sync.
- **Equations (drawing → LaTeX → picture)**: an `EQUATION` step (type 22) keeps its LaTeX in `text` and the picture of it in `url`. The backend renders the LaTeX with JLaTeXMath (`backend/core/equation`, package `io.writeopia.api.equation`: `LatexRenderer` black glyphs on a transparent PNG at `EquationImage.SCALE` = 3 pixels per point; unbalanced braces are refused since JLaTeXMath would draw them anyway) and stores it once per LaTeX in the public header-pictures bucket behind the CDN (`header-images/equations/<sha256>.png`: `/header-images/*` is the only path the load balancer serves from the bucket, anything else reaches the API gateway and answers 401; `GcpBucketEquationImageStorage`; a `data:` URL in debug mode; not counted in the user's storage). The apps show the picture at its pixel size over the scale, tinted with the text color (Compose `EquationDrawer`, Swift `EquationDrawer` + `EquationPictureLoader`), and the LaTeX as monospaced text while there is none. Routes in `backend/core/ai/.../routing/EquationRouting.kt` (mounted by `aiRoute`, over `EquationService` of the equation module): `POST /api/ai/equation/recognize` (premium + quota, `{drawing: <DrawingData JSON>}`; `DrawingRasterizer` draws the strokes black on white and `GenAiService.generateWithImageAndUsage` sends the PNG to Gemini, the first multimodal input of the backend; the LaTeX is parsed by `EquationLatexParser`, asked again once when it does not render; 422 when the drawing holds no math) and `POST /api/ai/equation/render` (any session, `{latex}`, 400 on bad LaTeX); both answer `EquationResponse{latex, imageUrl, error}`. A drawing's "…" opens `DrawingOptionsDialog` (Compose, shown from `TextEditor.kt` for every platform; native: `DrawingPreview` options button + `.confirmationDialog` and the context menu) whose "Convert to equation" replaces the DRAWING step in place through `WriteopiaStateManager.setEquation` / Swift `setEquation(stepId:)`, so undo brings the drawing back. The pencil of an equation emits `EquationEvent.Edit` (Swift `onEquationEdit`) and the app opens `EquationEditDialog` (an alert with a text field on native); Cmd+E on a text line emits `EquationEvent.Render`; the view model renders through `AiClients.equations()` (`EquationAi`, cloud only; Swift `EquationServing`/`EquationAPI` via `AppSession.equations`). Markdown export writes `$$latex$$` and the import reads a `$$…$$` line back. Production needs the two paths in `api-gateway-v2.yaml` (WriteopiaScripts2) and the AI service redeployed; the backend images install `fontconfig` for Java2D text.
- **Terms of Service and Privacy Policy (sign-up)**: the text is served by `GET /api/auth/legal/{terms|privacy}` (`backend/micro/auth`: `LegalRouting.kt`; the text and its `VERSION` live in `backend/core/auth/.../legal/LegalDocuments.kt`, English only). It is public and CDN-cacheable (`s-maxage=86400`, ETag = type + version): change the text only together with a new `VERSION`. Registering needs the "I agree" checkbox in the Compose `RegisterScreen` and the native `RegisterView`; the apps fetch the current version when submitting and send it as `RegisterRequest.acceptedLegalVersion`. The register route answers 400 unless it equals `LegalDocuments.VERSION`, and stores one `user_legal_acceptance` row per document (`terms`, `privacy`) in the transaction that creates the user; the account-deletion sweep removes them. Production needs `db-migrations/user_legal_acceptance/` (WriteopiaScripts2, hand-run) and the `/api/auth/legal/{type}` path in `api-gateway-v2.yaml`. Bumping `VERSION` makes older cached app copies fail with 400 until the CDN copy expires.
- **Welcome email (communication service)**: when an account is created (password `register` and the first Google sign-in) auth writes an `outbox_event` row on topic `user-signed-up` in the same transaction (`insertUserSignedUpEvent`, payload `UserSignedUpEventPayload{userId, email, name}` in `backend/core/pubsub`); Debezium publishes it and a push subscription wakes the communication service. `backend/core/communication` holds the logic (`SignUpCommunication`: SENT and MALFORMED ack, FAILED answers 500 so Pub/Sub retries, then the `user-events-dlq`), sending through `backend/core/email` (`EmailSender`, `WelcomeEmail`); `backend/micro/communication` is the Ktor service (`POST /api/communication/internal/events/user-signed-up`, `/health`), with no database so it runs as a GraalVM native image (`Dockerfile.native`, metadata recorded by `native-image/check.sh record`, checked in CI by `check.sh test`) that Cloud Run scales to zero (`communication.tf` in WriteopiaScripts2, internal ingress, only `pubsub-invoker` may call it). The event carries everything the email needs; decode it with `ignoreUnknownKeys` so auth can add fields first. Delivery is at least once: a person may rarely get the email twice. The service refuses to start without `MAILGUN_API_KEY`/`MAILGUN_DOMAIN` outside debug mode (`canSend`), since the log-only Mailgun fallback reports success and the event would be acked unsent. The event rows hold the email and name, so the account-deletion finalization removes them with the user (`deleteUserSignedUpEvents`; Debezium's outbox router filters out DELETEs). Apply the topic and Debezium's publish grant before deploying an auth that writes the event: a topic Debezium can't publish to stops its sink, account-deletion events included.
- **Email templates**: the words of every email (confirmation and registration codes, password reset, account deleted, export ready, welcome) live in `backend/core/email/src/main/resources/emails/<name>/` (`subject.txt`, `body.txt`, `body.html`), not in Kotlin; `EmailTemplate` fills `{{key}}` with the caller's values (HTML-escaped in the HTML only) and fails on a key it wasn't given. Edit the files to change an email; `EmailTemplateTest` renders each one with its caller's keys. The module registers `emails/` for GraalVM native images in its own `META-INF/native-image/io.writeopia/email/resource-config.json`, so the native auth and communication images find them: keep it when moving the files.
- **Paywall (premium check after sign-in)**: `GET /api/auth/subscription` (`SubscriptionRouting.kt`, mounted by `authRoute`) answers `SubscriptionResponse{premium, tier}`; premium is `user_entity.account_type` (set by the Stripe webhook of the billing service, `backend/core/billing` + `backend/micro/billing`), and every user is premium in debug mode. The price is kept only in Stripe: one multi-currency price (USD, EUR, BRL) read by the billing service, `GET /api/billing/prices` (public, cached 5 minutes) answering `BillingPricesResponse{defaultCurrency, prices[{currency, monthlyAmountCents}]}`. Every paywall shows it in the currency the backend suggests: the apps send their languages (`?languages=pt-BR,en`) and the answer carries `suggestedCurrency`, chosen by `LocaleCurrency` in `backend/core/locale` (language tags and their country; Brazil → BRL, the euro area → EUR, else the default); each price also carries `formatted` ("R$ 24,90"), written for those languages by `PriceFormat` in the same module. No client has its own currency or price-format rule: they show `formatted` as it is. Compose reads it with `BillingApi` (module `application/core/billing`; the paywall in `features/auth` uses it), Swift with `AuthAPI.billingPrices(languages:)`, React with `getBillingPrices` (`features/auth/billing.ts`), where the user can also switch currency and pay (Stripe Checkout, `POST /api/billing/checkout`). Billing is the third leg of the account-deletion saga: on `account-deletion-requested` it deletes the user's Stripe customer (cancelling the subscription), then publishes `account-deletion-billing-completed` (auth: `/api/auth/internal/events/billing-cancelled`, `account_deletion.billing_completed_at`); auth deletes the user only once documents, media and billing are done, so deletions wait for the billing service. A user in `DELETION_PENDING` can't start a Checkout, and a subscription that starts during the deletion is cancelled by the webhook. Checkout, the webhook and the deletion lock the `billing_customer` row (`SELECT … FOR UPDATE`) and decide from all the customer's Stripe subscriptions (premium while any is active/trialing/past_due); checkout reuses the open Checkout page (`checkout_session_id`), refuses a user with a subscription, and sends a pending payment to the portal. The signed-in billing routes verify the forwarded token with `JwtConfig.accessVerifier`. Login, register and email confirmation go to the paywall before the workspaces: Compose `Destinations.PAYWALL` (`PaywallViewModel`/`PaywallScreen`), Swift `AppSession.Phase.paywall` (`PaywallView`), React `/subscribe` (WriteopiaWebapp2). A premium answer stores the tier and goes on; otherwise the user can check again or sign out, which goes back to the space choice (where the free offline space is) like the sign-out of the settings; the web, which has no offline space, goes to the login and recommends the native apps at `writeopia.io/download`. At launch a signed-in user with no workspace goes through the paywall whatever tier is stored (Compose `LoginStatus.SUBSCRIPTION_REQUIRED`, Swift `resolvePhase`): it asks the backend and lets a premium user straight on to the workspaces; a workspace is only chosen past the paywall, so users who have one are never asked offline. The login stores the tier the backend sent, never PREMIUM on its own; a subscription answer that comes back after the account changed is dropped (Compose cancels the check on sign out, Swift `AppSession.sessionGeneration`). Prices are in the minor unit of the currency (500 JPY is ¥500): Compose `formatPrice` keeps a table of the currencies without two decimals, Swift takes the digits from `NumberFormatter`, React from `Intl.NumberFormat`. The React app asks on every page load (`requireSession`). **Cancelling**: the account settings of the Compose apps (`SubscriptionSection` over `SubscriptionController`, in `features/account`, mobile screen and desktop dialog) and of the native app (`SubscriptionSection.swift` in `SettingsFeature`) read `GET /api/billing/subscription` (`BillingSubscriptionResponse{source, renews, periodEnd, periodEndText}`: source `stripe`, `google_play` or null when nothing pays) and show nothing for a free account. A Stripe subscription is cancelled there with `POST /api/billing/subscription/cancel` (`BillingService.cancelSubscription`, customer row locked): it only stops renewing (`cancel_at_period_end`), premium stays until the period ends and the webhook takes it back as usual; 404 when no Stripe subscription pays. A Google Play one links to Play's subscriptions page, since only Play can cancel it. The apps send `?languages=…&timeZone=…` and show `periodEndText` as it is (written by `DateFormat` in `backend/core/locale`, like `PriceFormat`); keep the Compose and Swift texts the same. The web app keeps the Stripe Customer Portal. Production needs both paths in `api-gateway-v2.yaml`. Production needs the `/api/auth/subscription` path in `api-gateway-v2.yaml`. **Google Play (Android)**: Play's policy forbids selling the subscription in the Android app any other way, so there the paywall sells it through Play Billing (`StoreBilling`, `PlayStoreBilling` in `application/core/billing` androidMain; `rememberStoreBilling()` is null on the other platforms, which keep Stripe) and shows Play's price, never Stripe's. The product is `writeopia_premium` with the monthly base plan `writeopia-premium-plan` (the ids made in the Play Console, which can never be renamed or reused) (`GooglePlayProducts`, mirrored by `GooglePlayConfig` in the backend). The purchase carries the user id as its obfuscated account id; the app reports it to `POST /api/billing/google-play/purchase` (`GooglePlayPurchaseRequest`, answers `SubscriptionResponse`, 409 when it was bought for another account), and again when the paywall opens and on "check again". The billing service (`backend/core/billing/.../googleplay`: `GooglePlayBillingService` over `GooglePlayApi` (`subscription`, `acknowledge`, `cancel`, on the shared `wrWebClient`), called as its own service account with a metadata-server token, invited in the Play Console) reads the purchase from `purchases.subscriptionsv2`, requires the account id to be the signed-in user, acknowledges it (Google refunds after three days otherwise) and stores it in `google_play_subscription`; Google's real-time developer notifications come by Pub/Sub push to `/api/billing/internal/events/google-play` and read the purchase again; a read that started earlier never overwrites a later one (`observed_at`), and a replaced purchase stays `REPLACED`. Cloud Scheduler calls `/api/billing/internal/reconciliation/google-play` every hour to read again the subscriptions whose paid period ended while they still grant premium (a lost notification). Every billing transaction locks in one order: `billing_customer`, then the user row (`AccountTier.lockAccount`), then the Play rows, and never around a call to Google; recording a purchase checks inside that lock that the account isn't being deleted. Premium is decided in one place for both, `AccountTier.sync` (with the user row locked): premium while Stripe or Play pays, taken back only when billing gave it (`premium_granted` on each source). The account deletion cancels the Play renewals too. Production needs `db-migrations/google_play_billing/` and `google-play-billing.tf` (WriteopiaScripts2) and the Play Console steps in its README.
- **Sign in with Google**: `POST /api/auth/login/google` (tokens in the body) and `/api/auth/login/google/web` (HttpOnly cookies, like `/api/auth/login/web`), both in `GoogleAuthRouting.kt` over `GoogleAuthService`. The request (`GoogleLoginRequest`) carries a Google ID token (Android Credential Manager, the web's Google Identity Services button) or an authorization code + PKCE verifier + redirect URI + client id (the desktop loopback flow, `DesktopGoogleSignInLauncher`), which the backend exchanges with the client secrets of `GOOGLE_OAUTH_CLIENT_SECRETS` (`clientId:secret,…`): it must hold both the desktop client and the Compose web client (`GoogleOAuthConfig.WEB_CLIENT_ID`), whose GIS popup sends a code with no PKCE verifier and the page origin as redirect URI; a client missing there fails the exchange with 401. The ID token is checked against Google's keys with the accepted audiences of `GOOGLE_OAUTH_CLIENT_IDS` (default: `GoogleOAuthEnv`), and must carry a verified email. The account is found by `external_identity` (`provider`, Google's `sub`), else by the verified email, which links the identity to it for good (an unconfirmed account is activated), but only when Google is authoritative for the address (`GoogleIdentity.isEmailAuthoritative`: Gmail, or a Workspace account, i.e. an `hd` claim); any other address answers 412 and the user signs in with the password. A linked account stays as it is, found by its subject even after the Google email changes. Two first sign-ins racing on a unique constraint are run once more with the same ID token (`GoogleAuthService.login`), so a 409 only means a taken username. With no account the route answers 422 `GoogleSignUpRequiredResponse{idToken, email, name, suggestedUsername}`: the apps ask for a username and the Terms (Compose `GoogleSignUpDialog` from `AuthMenuViewModel`, React `GoogleSignUpDialog`) and send the returned ID token back with `username` and `acceptedLegalVersion`; the account is then made like a registration (ACTIVE, unusable random password, a workspace, the legal acceptance rows), 409 when the username is taken. Client ids are public and committed (`GoogleOAuthConfig` in the apps; the web reads `VITE_GOOGLE_WEB_CLIENT_ID`); a button stays hidden while its client id is a placeholder. The native iOS/macOS app (`AuthFeature`: `GoogleSignIn.swift`, `GoogleSignUpView.swift`, the button in `LoginView`) uses an "iOS" OAuth client (`GoogleOAuthConfig.clientID`, mirrored by `GoogleOAuthEnv.IOS_CLIENT_ID`, bundle id `io.writeopia.WriteopiaNative`, one client for iOS and macOS): SwiftUI's `webAuthenticationSession` opens Google with PKCE and catches the reversed-client-id redirect, the code is exchanged on the device (`GoogleTokenExchanger`, iOS clients have no secret) and the ID token goes to `/api/auth/login/google` (`AuthAPI.loginWithGoogle`, which reads the 422 body through `APIClient.sendReturningStatus`). App Store guideline 4.8 asks for Sign in with Apple beside it before an App Store release. Production needs `db-migrations/google_sign_in/` (WriteopiaScripts2) and the two gateway paths.
- **Claude Code MCP (live writing)**: the Compose desktop app and the native Mac app each run a local MCP server, off until turned on in the AI settings ("Allow Claude Code to write"), on `127.0.0.1:47615` (`POST /mcp`, JSON-RPC answered as plain JSON, no event stream), so one install of the Claude Code plugin works with whichever app runs. No secret, by choice: what reaches 127.0.0.1 runs on this computer, and the switch is the consent (the switch lives in Java prefs node `io/writeopia/claudecode` on desktop, `UserDefaults` `wr.claudeCode.enabled` on the Mac). Web pages are kept out by the `Origin` (not localhost: 403) and the `Host` (not `127.0.0.1`/`localhost`/`[::1]` at the port: 403, against DNS rebinding); keep both checks. Fourteen tools. `read_document(document_id, offset?)` (read only, no AI mode): a whole document as Markdown without opening it (the editor's state when it is the document on screen; else Compose `RepositoryLiveReader` over the local database, Swift `session.documents.document(id:)`, which fetches one not on the device), in parts of 20,000 characters cut at a line break, the answer giving the offset of the next part (`ReadReport.kt`/`ReadReport.swift`, word for word the same, the Markdown aside). `search_documents(query, limit?)` (read only, no AI mode): the global search of the app, every word by word prefix in titles and text, this device and the backend merged (Compose `AppLiveSearch` over `SearchRepository` + `mergeSearchItems`, the folder of each document read from the database; Swift `session.documents.searchAll`, the passage being the first prose step holding the words); the answer (each document with its document_id, folder path and an excerpt of about 160 characters around the first match with the words in **bold**, then the folders whose name matches, at most 25 documents, 10 by default) is built by `SearchReport.kt`/`SearchReport.swift`, word for word the same (`SearchReportTest.kt`/`SearchReportTests.swift` hold the same cases). `get_current_place(include_content?)` (read only, no AI mode): the open document (id, title, folder path, tags, locked, header picture) with its content as Markdown up to 20,000 characters (each app's `DocumentToMarkdown`), or the folder open, and what the person did since Claude's last call (`DocumentSnapshot` of the document at the end of each call: moved elsewhere, or blocks added/changed/removed); the text comes from `PlaceReport.kt`/`PlaceReport.swift`, word for word the same. In AI mode, `append_to_document` without a `document_id` refuses when the person moved to another document since Claude's last call, and says where they are. `set_header_image(document_id?, description?)`: the cloud AI draws a header picture from the document (Compose: the editor's `NoteEditorViewModel.drawHeaderImage`, handed to the bridge as a `HeaderPainter` on attach; Swift: `HeaderImagesModel.drawAndKeep` + `setHeaderImage`), kept in the workspace pictures, refused when the header already has one or offline. `list_tags` (read only) and `add_tags(tags, document_id?)`: by name, a catalogue tag with the same name (any capitalization) is reused, else made (Compose `RepositoryLiveTags` over `DocumentTagRepository`; Swift through the editor's `LiveTagger`, i.e. `NoteEditorViewModel.addTag`/`createTag`); never removes a tag. `list_documents(folder_id?)` (read only, no AI mode: the documents right inside a folder, the open one by default, with their ids, text built by `DocumentList.kt`/`DocumentList.swift`, word for word the same; Compose reads them through `LiveFolders.documents`, the Mac from `allContents`). A Markdown line holding only `[title](writeopia://document/<document_id>)` becomes a `DOCUMENT_CARD` step (`documentLink` + `text` = the title; drawn as a card with the first lines of the linked document), which opens that document when clicked; the same address inside a line stays an ordinary link. `publish_presentation(title, html, document_id?, presentation_id?, folder_id?)` and `list_presentations(document_id?)` (no AI mode, see Web presentations below). `finish_writing` (Claude says it is done: AI mode ends at once instead of after the 60 s timeout, after any call still writing), `list_folders` (read only, no AI mode: the folder tree with ids and the folder open in the app, text built by `FolderTree.kt`/`FolderTree.swift`, word for word the same) and three that only add: `create_document(title, markdown?, folder_id?)`, `append_to_document(markdown, document_id?)` (no id: the document open in the editor) and `create_folder(name, parent_folder_id?)`, which returns the `folder_id` to pass to the others; without an id, the folder open in the app (desktop: `NotesNavigationUseCase`; Mac: `DocumentsRouter.shownFolderId`, the folder view shown last), checked to exist; a new folder is shown (desktop `OpenRequest.Folder`, Mac `ClaudeCode.openFolder`). Desktop folders go through `RepositoryLiveFolders` (the folder repository, sent by the workspace sync), Mac folders through `session.documents.createFolder`. The app opens the document and types the Markdown into the editor on screen a few characters at a time, through the editor's own state manager, so saving and sync are the usual ones; the trailing empty paragraph is filled (keeping its id), nothing is ever removed, so no tombstones. Kotlin: `application/features/claude_code` (`LiveMarkdown`, `LiveWriter`, `LiveDocuments`, `McpHandler`, `ClaudeCodeBridge`; `ClaudeCodeServer` on Ktor CIO in jvmMain, installed by `MainDesktop`; the desktop `TextEditorScreen` attaches its manager; `DesktopApp` navigates on `openRequests`). Swift: `LiveMarkdown` (Writeopia), `LiveEditors`/`LiveWriter` (WriteopiaUI; `NoteEditorView` attaches after `open`), `ClaudeCodeFeature` (server on `NWListener`, `McpHandler`, `LiveDocuments`, settings section; `MacMainView` configures it); the Mac sandbox needs `ENABLE_INCOMING_NETWORK_CONNECTIONS`. The Claude Code plugin lives in its own repository, `Writeopia/writeopia-claude` (local checkout `../writeopia-claude`): `.claude-plugin/marketplace.json` (marketplace `writeopia`) and `plugins/writeopia` (`plugin.json`, `.mcp.json` pointing at `http://127.0.0.1:47615/mcp`, the `/writeopia:plan` skill). Keep its skill in step with the tool names and descriptions here. The settings show one command, `claude plugin install writeopia --marketplace Writeopia/writeopia-claude` (no tools-only alternative, by choice). Both sides must read Markdown the same way and answer the same tool texts: `LiveMarkdownTest.kt` and `LiveMarkdownTests.swift` hold the same cases. Compose text fields keep their own copy of the text, so each typed update gets a new `localId` and keeps the focus where it was. **AI mode** (`ClaudeCodeBridge.aiMode` / Swift `LiveEditors.mode`): on from the first call (`WRITING`), `WAITING` between calls, off 60 s after the last one or when the person presses Stop on the banner (`ClaudeCodeAiModeBanner`, over the whole window on both apps). While on: the editor takes no clicks, drags, typing nor shortcuts but still scrolls (Compose `Modifier.blockedInAiMode()` + `MainDesktop` drops key events; Swift `WriteopiaStateManager.isInputLocked`: text views not editable, rows not hit-testable, no undo) and the writing agent is stopped and dismissed. Stop saves the block as far as it was typed, the call answers `isError` with the `STOPPED` text telling Claude not to call again, and calls are refused for 60 s (tickets: `beginWriting`/`endWriting`/`isStopped`). Turning the server off resets AI mode. The tools answer in the private (offline) space too, `list_folders` and `list_tags` included: turning Claude Code on is the person's choice to share that content with it, so don't gate them on an online workspace. The settings say so next to the switch (`claude_code_privacy` in Compose, the lock row of `ClaudeCodeSettingsSection.swift`): while it is on, what Claude Code reads (private space included) goes to the AI service it uses, so those documents are no longer private; keep that notice in step with what the tools can do.
- **Desktop tabs**: both desktop apps have tabs, each with its own navigation (Notion-like); the open tabs come back at the next launch (the place of each tab and the active one, not the back history). **Compose desktop** (`common_flows/wide_screen_common/.../notes/desktop/tabs/`): `DesktopTabsState` (plain state, never empty: closing the last tab leaves a root tab) holds `DesktopTab`s; each tab is a `ViewModelStoreOwner` with its own `NavHostController`, and `DesktopApp` composes **only the active tab** (`key` + `SaveableStateHolder.SaveableStateProvider` + `LocalViewModelStoreOwner provides tab`), so a hidden tab keeps its back stack (saveable controller) and view models, and the editor attached last to `ClaudeCodeBridge` is always the visible one. Each tab has its own injectors fed `keyboardEventFlow.filter { active tab }` (`NotesMenuKmpInjection.desktopForTab`, not the cached `desktop`), since hidden tabs' view models stay alive. Only the active tab's back stack writes `NotesNavigationUseCase` and the shell (breadcrumb, side menu, new-note folder, Claude's current folder); `DesktopTab.notesNavigation` keeps each tab's folder for when it comes back. Callbacks outside the tab read `tabsState.active.navController` when used (`GlobalHeader` takes a lambda). Saved per workspace in Java prefs `io/writeopia/tabs` (`PrefsTabsStore`, values ≤ 8 KB: titles cut short); The strip sits in the header itself, beside the back arrow (one bar, like the native Mac app); the folder path is not in the header: each folder screen shows its own `FolderBreadcrumb` at the top of its notes (`DesktopNotesMenu` header, like the mobile and Swift apps). A double click on the bar's empty space zooms the window. `DesktopApp(tabsStore = null)` (the web) has one tab and no strip. Shortcuts in `MainDesktop`'s `onPreviewKeyEvent` (before the editor, which would take Ctrl+Tab): Cmd/Ctrl+T, W, 1…9 (9 = last), Ctrl+(Shift+)Tab, Cmd/Ctrl+Shift+[ ]; ignored in AI mode; `isAcceptAiEvent` ignores Ctrl+Tab. Middle click / Cmd/Ctrl+click (no Alt: Cmd+Alt is multi-selection) / right-click menu open in a background tab (`openInNewTabGestures`, `LocalOpenInNewTab` for the notes cards). **Native Mac**: the app draws its own tabs inside each window (`MacTabs.swift`), not AppKit window tabs (`NSWindow.allowsAutomaticWindowTabbing = false`): AppKit's tab bar takes the whole width and can't be hidden with two tabs. `MacTabsView` (shown by `RootView` only in the `.ready` phase, so the space choice, sign-in and setup have no tabs) holds `MacTabs` (never empty) of `MacTab`s, each with its own `DocumentsRouter`, `OpenEditors` and selected screen; only the active tab's `MacMainView` is drawn (`.id(tab.id)`), so editors and Claude Code follow it. The tabs are glass capsules in the middle of the toolbar (`MacToolbarTabs`, one capsule per tab, each as wide as its title up to 220 pt, at least 110, then + for a new one), so the row grows as tabs are added. The screens place them themselves through the `toolbarTabs` environment value (`ToolbarTabsItem`, WrDesign) in place of their title capsule (folder title with its icon picker, editor `TitleView`), since a pushed screen's toolbar replaces the middle item of the views around the navigation stack; `MacMainView` places them only for search and settings. Tab titles come from the route, a document's from the window title the editor sets (`windowTitleChanged`). Commands (`TabCommands`, via `focusedSceneValue`): Cmd+T, Cmd+W (closes the tab while there are several, else the window), Cmd+Shift+[ ]. The tabs of a window are saved in `@SceneStorage("tabs")` (`StoredTabs`: workspace id, places, active index; the old per-window `tab.place` is read once) and every restored tab goes to its place at launch; `NSQuitAlwaysKeepsWindows` is registered as a default so the windows come back. `OpenTabs` (by tab id, every window) lets Claude Code bring forward the tab showing a document; presentation windows never tab. **Claude Code opens its own tab** unless it writes into the active tab's document (both apps): `create_document` and `create_folder` open a new tab; a document shown in another tab is shown there instead; tools without `document_id` use the active tab.
- **Web presentations (Claude Code → public page)**: Claude Code turns a document into a slide deck written as one self-contained HTML page (the `/writeopia:present` skill of the plugin, with its `deck-skeleton.html`) and publishes it with the MCP tool `publish_presentation`; the app sends it to `POST .../document/{documentId}/web-presentations` (`PublishWebPresentationRequest{title, html, presentationId?}`, premium, at most 3 MB: `WebPresentationsService.MAX_HTML_BYTES`, mirrored by `LiveDocuments.MAX_PRESENTATION_BYTES` and the Swift `maxPresentationBytes`; the local MCP servers take 8 MB bodies for it). The documents service writes the page to its own public bucket (`GcpBucketWebPresentationStorage`: `presentations/<workspaceId>/<id>/index.html`, `PRESENTATIONS_BUCKET_NAME`; production sets `PRESENTATIONS_BASE_URL=https://slides.writeopia.io`, the load balancer serving the bucket there, else `https://storage.googleapis.com/<bucket>`; 60 s cache) and keeps a `web_presentation_entity` row (`WebPresentationEntity.sq`, mirrored in `docker/postgres/init.sql` and `db-migrations/web_presentations/` in WriteopiaScripts2). The pages run their author's scripts: slides.writeopia.io is the same site as writeopia.io, so the load balancer serves it with `Content-Security-Policy: sandbox ...` (backend bucket `presentations` in WriteopiaScripts2), which puts every page in an opaque origin, cross-site to writeopia.io, so it gets none of the SameSite=Strict session cookies and can't set cookies for writeopia.io. Never drop that header, and never serve the bucket under writeopia.io or app.writeopia.io themselves; in debug mode `DebugWebPresentationStorage` keeps them in memory and the backend serves them itself under `Content-Security-Policy: sandbox`. Publishing again with a `presentationId` overwrites the same object, so the link stays. Each presentation has a `folder_id` (`PublishWebPresentationRequest.folderId`, `WebPresentationApi.folderId`, default `root`; `db-migrations/web_presentations/2_folder.sql`) and a per-user favorite (`user_presentation_favorite_entity`, `3_favorites.sql`, sent as `WebPresentationApi.favorite`); `PUT .../web-presentation/{id}` (`UpdateWebPresentationRequest{folderId?, favorite?}`) moves it or sets the favorite without its page. In the documents menu a presentation behaves like a document: it is an item of the menu (Compose `PresentationMenuItem` in `core/utils`, merged into `NotesUseCase.listenForMenuItemsByParentId` and the favorites, drawn as `MenuItemUi.PresentationUi` by `PresentationItem` in `NotesCardsScreen` and `PresentationRow` in the side tree; Swift `FolderItem.presentation` in `FolderContentsView` and `SidebarFolders`), selected, dragged into folders, favorited and moved with "Move to…" like the others; Delete in the selection unpublishes it, Copy and AI Summary are hidden with one selected (`selectionHasFolders`), and a click opens its link in the browser. A presentation whose folder is gone shows at the top level. The apps keep a local copy of each card (title, link, folder, favorite, never the page), so cards show offline: Compose `WebPresentationsRepository` over `WebPresentationCommonDao` (SQLDelight `webPresentationEntity`/`26.sqm`, Room `WebPresentationRoomEntity`/`MIGRATION_41_42`, in memory on the web), Swift `WebPresentationsRepository` over `web_presentation` in `LocalDocumentsRepository` (`AppSession.presentationCards`). Moves and favorites are written locally with a pending flag and sent by `sync` (the menu syncs when it opens and on `WebPresentationsApi.changes` / `Notification.Name.webPresentationsChanged`); a card gone from the backend leaves the menu; unpublishing needs the network. The MCP tool puts a new presentation in the folder of its document unless `folder_id` is passed (checked to exist; `LiveFolders.folderOf`, Swift `folderOf`), and a republish without `folder_id` keeps its folder. **The editor's Presentation button makes them too**, and it is the only kind of presentation there is: the slides of the app (generated, stored and played inside the apps, by the cloud or the local AI) were removed with their tables (SQLDelight `27.sqm`, Swift `dropSlidePresentations()`, backend `db-migrations/slide_presentations_removal/` in WriteopiaScripts2), routes and search results, and the SDK's `Presentation`/`Slide`/`PresentationPrompt`/`PresentationMarkdownParser` and the `writeopia_presentation` plugin went with them. In an online workspace (a free account gets the premium notice; the private space has no button) "Create presentation" calls `POST .../document/{documentId}/web-presentations/generate` (`GenerateWebPresentationRequest{folderId?, model?}`, premium), which answers **202** with a `WebPresentationJobApi{id, documentId, status, presentation?, error?}`; the apps follow it with `GET .../web-presentation-job/{jobId}` every 2 s (at most 6 min, 3 failed reads in a row give up) and show the stage (`queued`…`publishing` → "Starting…", "Planning the presentation…", "Writing the page…", "Checking how it looks…", "Fixing what didn't look right…", "Publishing…", unknown → "Working…": Compose `WebPresentationsApi.stageText`, Swift `WebPresentationJob.stageText`, keep the two tables the same); Compose `PresentationsController` over `WebPresentationsApi.generate(onStage)`, Swift `PresentationsViewModel` over `WebPresentationGenerating.generatePresentation(documentId:onStage:)` after the pending edits are flushed. The job (`web_presentation_job_entity`, `WebPresentationJobEntity.sq`, `db-migrations/web_presentation_jobs/`; kept a day, a person's unfinished job for the same document is answered instead of a new one, a job that hasn't moved for 7 min reads as failed) runs `WebPresentationGenerator` in the background (`WebPresentationJobs`; the documents service has `cpu_idle = false` so it keeps CPU after the response). The generator is a fixed pipeline of single-purpose AI calls with JSON or HTML answers, the Kotlin code deciding what comes next (`generation/DeckPrompts.kt`): the **planner** decides whether the document is a *brief* (it describes the presentation it wants: its requests win) or *content* to present, and plans the page (`DeckPlan`); the **writer** writes the whole page, scripts included, exposing `window.writeopiaDeck = { count, current(), go(i) }`; **static checks** (`PageChecks.static`: size, the contract, no fetch/XHR/WebSocket/forms, scripts only from the allowed CDNs); the **renderer** service (`backend/micro/renderer`, Playwright + Chromium, private Cloud Run service called with an ID token from the metadata server: `HttpPageRenderer`, `RENDERER_URL`; contract `RenderRequest`/`RenderResponse` in `backend/core/models`) loads it with only fonts and the CDNs reachable and screenshots the opening view and each `go(i)`, reporting errors, blank and unchanged screens (`PageChecks.rendered`); the **reviewer** (Gemini with the screenshots, `GenAiService.generateWithImagesAndUsage`) judges them against the plan (`DeckReview`); problems go back to the writer for a **repair**, at most 2, within 8 AI calls and 4 min. The best page without hard problems is published (in the folder of the document); none means the job fails. Without `RENDERER_URL` (local runs) pages are only checked statically. The pages run their own scripts: that is safe only because slides.writeopia.io serves them under `Content-Security-Policy: sandbox`, and the renderer runs them away from any credentials; keep both. The model is `GENAI_MODEL`; thinking budgets, the output limit and a 180 s timeout are set per call (`GenerationOptions`), and a job is cut at 6 min. Each call's tokens are recorded in `ai_usage` (operation `web_presentation`), but presentations don't draw on the monthly token quota (one deck can use most of it): a person may start `WEB_PRESENTATIONS_PER_DAY` (default 10) a day, else 429 with the same text on both apps. A job reported stalled stops at its next stage (its status update finds the row failed), so it never publishes behind the person's back; two starts at the same moment keep the oldest job. The renderer refuses WebSockets (`routeWebSocket`), reports redirects that leave the allowed hosts, and runs Chromium without direct WebRTC UDP; the published pages themselves can still load images from anywhere, so the sandbox, not the network, is what protects viewers. **Editing the texts**: a page made this way keeps every visible text in one JSON block, `<script type="application/json" id="writeopia-content">{"slides":[{"id":"s1","fields":[{"key":"title","text":"…"}]}]}</script>` (`WebPresentationContentApi`), drawn by `PresentationContent.BINDING_SCRIPT` into the elements marked `data-wr="s1.title"` (written empty in the HTML). The checks enforce it (`PageChecks`: the block is valid, every key is drawn and every mark has a key, no longer text is also written in the page; the renderer reports `boundTexts` after loading and each must equal its text), so the texts can change without the AI: `GET .../web-presentation/{id}/content` answers `WebPresentationContentResponse{editable, content}` (editable false for a page without a block: Claude Code's, or older ones), `PUT` with `UpdateWebPresentationContentRequest{content}` checks that only texts changed (same slides and keys in the same order, `PresentationContent.problems` limits), writes the JSON with every `<` as `\u003c` (no text can close the script) into the stored page (`WebPresentationStorage.read`), byte for byte otherwise, and republishes it at the same link (the 60 s cache delays it). Apps: "Edit" in the "…" menu of a presentation card opens `PresentationEditHost` (Compose, `PresentationEditor` in note_menu, hosted by `DesktopNotesMenu`/`MobileChooseNoteScreen`; the web lists no presentations) and the Swift edit screen from the card's context menu: one card per slide, a field per text (label from the key: `point1` → "Point 1"), "Update"; the texts are the same on both apps. **Adding and removing slides** can't be done without the AI (only it knows how its page lays out the slides: markup, count, dots, positions). On the edit screen "+" ("Add a slide here", before the first card and after each) opens a box in its place, three lines tall and growing, to say how the slide should look (empty lets the AI choose); its "Add slide" only puts a new card in the list, and "−" (not on the last slide) only takes one out. Nothing is sent until "Update", which sends everything at once: texts alone go through the PUT above, behind a short loading dialog; with slides added or removed it doesn't block the person: the screen closes and the change runs as an AI task (Compose `AiTaskManager`, type `PRESENTATION`, id `presentation-slides-<presentationId>-…`, its description telling the stage; the native app's `AiTasks` of `AppSession`, with its indicator in the documents menu), and a presentation opened while its task runs waits for it before showing its texts. The task calls `POST .../web-presentation/{id}/slides` (`EditWebPresentationSlidesRequest{slides}`: the presentation as it should end up, kept slides by `id` with all their fields, new ones with only an `instruction`, removed ones left out; the kept ones in their order) answers 202 with a `WebPresentationJobApi`, followed the same way. The job row has `kind = 'slides'` and the `presentation_id` from the start; one change of a presentation runs at a time (409 otherwise); `WEB_PRESENTATION_EDITS_PER_DAY` (default 30) a day, apart from the generation limit. `WebPresentationSlideEditor` turns the request into a `SlidePlan` (`SlideChanges.plan`: new slides get ids `s<n>`; refused when the kept slides aren't the original's in order with their keys, or when only texts changed), puts the edited texts into the page without the AI, asks the AI once for the page with all the slide changes, then checks it without the AI: `PageChecks.static`, `SlideChanges.problems` (the content block has exactly the planned slides in order, kept ones with exactly their texts, new ones with texts), the renderer (`writeopiaDeck.count` equal to the original's plus the new minus the removed, every text drawn, the slides from the first change on pictured: `RenderRequest.from`), and a reviewer on the new slides next to one that was there; problems go back for at most 2 repairs. The page is published at the same link only if the stored page is still the one the change was made from (`WebPresentationsService.replacePage`). Once done the apps read the texts again. Once done, the app opens the page in the browser and shows it (title, link, copy) in the dialog/sheet, and the menu card comes from the usual `changes` signal; the editor never lists the presentations of a document: they live in the documents menu. Errors read the same on both clients (`translateGeneration` in Swift maps the statuses `APIClient` drops the body of). `GET /api/presentation/{id}` is the public, stable link (302 to the page; 404 once unpublished); `GET .../web-presentations` lists them and `DELETE .../web-presentation/{id}` unpublishes (object and row). A workspace deletion removes its pages first (`WebPresentationStorage.deleteWorkspace`), a document deletion leaves them up. The document is not required to exist on the backend (a document just made may not have synced). Apps: `WebPresentationsApi` / `ApiLivePresentations` (Compose, online workspace only) and `WebPresentationsAPI` / `AppSession.webPresentations` (Swift) answer the same error texts, since Claude reads them; they are opened, moved, favorited and unpublished from the documents menu. Production needs the bucket and env var (`terraform apply`), the three migrations, and the gateway paths in `api-gateway-v2.yaml` (publish/list per document, list per workspace, PUT/DELETE per presentation, the public link).
- **Client token cache**: the shared `HttpClient` (`WriteopiaConnectionInjector`) reads the signed-in user's bearer tokens once and keeps them in `WriteopiaConnectionInjector.tokenCache` (`BearerTokenCache`), with Ktor's own cache off (`cacheTokens = false`): Ktor's `clearToken` is only scheduled while a refresh holds its lock, and requests read its copy without the lock. `clearCachedTokens()` takes effect before it returns; a token read that a clear overtook is read again; a refresh that a clear overtook is neither kept nor used to retry the refused request (it was the previous account's). Every platform's `AuthCoreInjectionNeo` wraps its repository in `TokenCacheClearingAuthRepository`, which clears after (in `finally`) every token save or clear, user selection or unselection, logout and `useOffline`; without it a sign-out followed by another account's sign-in kept sending the first account's token (the second account saw the first one's workspaces). `TokenManager.refreshTokens` drops tokens that come back after the account changed. Build any new `AuthRepository` through that wrapper. Don't read the tokens on every request instead: the desktop decrypts them with PBKDF2 on each read.
- **SDK vs Application**: SDK modules (`writeopia*`, `plugins/*`) must not depend on `application/*` modules
- **Version bumping**: SDK version in `build.gradle.kts` extra property, app version in `application/composeApp/build.gradle.kts`
- **Code style**: Project uses ktlint. Run `ktlintFormat` before committing.
- **File naming**: Documents use `{Title}_{id}.wrdoc.json`, folders use `{Title}_{id}.wrfolder.json`

## Useful Files & Locations

- `gradle/libs.versions.toml` - Centralized dependency versions
- `settings.gradle.kts` - Module includes
- `build.gradle.kts` - Root build config, SDK version
- `CLAUDE_CODE_WRITEOPIA_MANUAL.md` - Complete document format reference
- `README.md` - Public documentation
- `.github/workflows/` - CI/CD pipelines
- `docker/postgres/docker-compose.yml` - Local development database
- `backend/core/database/src/main/sqldelight/` - Backend SQL schema
- `application/core/persistence_sqldelight/src/commonMain/sqldelight/` - App SQL schema

## Story Step Positions

The key of a step in `Document.content` (`Map<String, StoryStep>`) is its **position**: a rank (sort key), not a list index, and the same value goes to the `position` column (local databases and backend) and to the sync API. Existing data was renumbered once to the ranks of 0, 1, 2… (order kept): SQLDelight migration `21.sqm`, Room `MIGRATION_36_37`, the native app's `migratePositionsIfNeeded` (meta key `positions_rank`), and `db-migrations/story_step_positions/` in WriteopiaScripts2 for production Postgres (hand-run, not applied yet). The older `20.sqm`/`MIGRATION_35_36`/`positions_integer` (whole numbers 10,000 apart) still run first on old installs. The rules:

- **String ranks, never renumbered**: positions are rank strings everywhere (map keys, `StoryStep.dbPosition`/links, the API `position` field, the `TEXT` columns, `String` in the native app). `Rank` (`writeopia_models/.../utils/iterables/Rank.kt`, mirrored by `WrModels/Rank.swift`, which must make the same keys) is fractional indexing: ten zero-padded decimal digits (`Rank.FIRST` = `0001000000`, `Rank.at(i)` for the i-th step of a document written in order) plus an optional base-36 fraction (`0-9a-z`, no trailing `0`). Ranks compare as plain strings (byte order equals Postgres collation for digits and lowercase). A step written after the last one gets the next integer (`Rank.after`); a step added between two others gets `Rank.between`, which always exists, plus a 2-character random suffix so two devices inserting at the same spot don't collide (`Rank.jitter = false` in tests that assert exact keys). No other step ever moves to make room. `Rank.NONE` (`""`) sorts below every rank and is used as a "no position" sentinel. Numbers on the wire (old documents, tutorials, older clients) are read as `Rank.at(number)` (`RankSerializer`, the Swift `StoryStep` decoder). Presentation tables keep numeric positions (slide indexes).
- **Inserting**: `insertBefore`/`insertAfter`/`insertAll` return an `Insertion` (map, keys). `addAtPosition(p)` puts the step at `p` when free, otherwise right before the step at `p`; `addAfterPosition(p)` puts it right after the step at `p`. Callers that need the position of a new step read it from the result (`WriteopiaStateManager.addAtPosition` returns it), never from arithmetic on `p`.
- **Save the keys**: whole-document saves (`insertDocumentWithContent` in SQLDelight, Room and the backend) write each step at its map key, never at its index; per-step saves use the key passed in. `StoryStep.dbPosition` is only informational (the position the step was loaded with) and is never preferred over the key.
- **Maps are sorted by key**: every state the manager emits is sorted (`toSortedMutableMap`, `NextPositionCalculator.calculate`), and the editor draws the map in its own order. Code that builds a map with `+` must pass it through `NextPositionCalculator.calculate` (which sorts and relinks).
- **Neighbours come from the map**: `nextPosition`/`previousPosition` on a step are a cache for the UI (drag targets, keyboard selection). Every state the manager emits is a sorted map (`toSortedMutableMap`, `mapValuesSorted`, `NextPositionCalculator`); never build a state with `mapValues`, `+` or `toMap()`, which return a `LinkedHashMap` and lose the O(log n) lookups. Structural operations (line break, delete, move) read the neighbours from the keys (`nextKey`/`previousKey`, backed by `lowerKeyOrNull`/`higherKeyOrNull`/`lastKeyOrNull` in `SortedMapFactory.kt`: O(log n) on the JVM `TreeMap`, a scan elsewhere) and relink afterwards, so a stale link can never place a step on top of another. A single insert or removal relinks only its neighbours (`NextPositionCalculator.relinkAround`); multi-step changes use `calculate`.
- **Native app**: `iosAppNat` follows the same rules. `Positions.swift` (Editor package, `Writeopia` target) holds `insert(_:after:)`/`insert(_:before:)`/`append`/`place` on `[String: StoryStep]`, `ContentManager` and `WriteopiaManager` never renumber, `loadDocument` keeps the stored positions (resolving duplicates), and `NoteEditorViewModel` re-stamps a step whose position changed so the sync sends it. `positioned(_:)` is only for brand-new documents and test fixtures.
