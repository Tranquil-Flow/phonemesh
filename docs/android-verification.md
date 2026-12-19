# Android qualification record

## v0.1.3 release, 18–19 Dec 2026

Release line: the v0.1.3 group work (`b1c4e1e`), merged with published v0.1.2 (`f7780b3`), the phone-session fixes
(0.1.3, code 5), the Help pictures for alerts and listening, and the release docs. Runs on `git archive` of each named
commit, offline Gradle 8.13, JDK 17, emulator API 35 (read-only image, emulator only).

- **Code gate** (`scripts/check.sh` set) on `67cba60`: Python **337** passed; JUnit core **1,003**, hub **185**,
  radio-ble **112**, app debug **132**, release **139**, demo **166**; 0 failures, 0 skipped; lint, network boundary,
  demo and hub builds OK. Repeated on the release commit before the release build.
- **Size.** Unsigned arm64 16,827,236 B (ceiling 16,843,620 B); armv7 14,817,542 B (ceiling 14,821,000 B). Signed
  ceilings 17,077,503 B / 15,070,477 B (signed v0.1.2 + 256 KiB).
- **Emulator, broad** on `be4fe2d`: 77 instrumentation classes, 991 tests; 71 classes passed outright, crash buffer
  empty. Left out, as for v0.1.2: classes that need real speech, GPU models, device measurement or a pack server
  (DeviceMeasurement, DeviceSpeech, NativeSpeech, SpeechComparison, PictureGpuModelsCheck, PackEquivalence,
  PackDownload).
- **Emulator, re-runs.** The clipboard, language-timing and two screenshot classes failed only while Android's
  "System UI isn't responding" dialog covered the emulator; with that dialog answered **Wait** before each class they
  passed on `67cba60`, with Help, how-to pictures, accessibility and all 60 screen checks (9 of 11 classes, 222 tests).
  `RadioActivityTest.oneTapIsEnoughWhileTheRadioIsBeingPaired` used a 100 ms connect wait that the tap itself
  outran on the emulator (passed on v0.1.2); with a 1 s wait it passed 3 runs of 3 on `4c9c7d0`, as did
  `HelpActivityTest` and `HowToViewTest`.
- **Known emulator limit.** `PictureLooksTest.theOneTimeTrialSaysHowFarItIsThenNeverRunsAgain` runs past the 30-minute
  harness limit on the emulator's software graphics, on v0.1.2 (`f7780b3`) as on v0.1.3. Not a release blocker; the
  picture trial is run on real phones.
- **Phones** (development-signed 0.1.3 builds, 16–18 Dec): see the release notes.

## v0.1.3 card 3: handover to a non-contact and the listening permission, 2026-12-02 — built, verifier runs pending

**Builder record only.** Under the card's verifier-only placement the ordinary verifier owns every Gradle and emulator
run; nothing here was built by Gradle or run on an emulator by the builder. As development evidence only, the builder
compiled the core module and its tests outside Gradle (the cached Kotlin 2.2.10 compiler, JDK 17) and ran them with
JUnit 4.13.2: see "Builder development evidence" below. The app and its tests were checked by reading only.

- Preserved series: base `7f425872`, first commit `6b009a11` (four WIP blobs), second `16ea6f74` (version 0.1.3 /
  code 4), third `330a67bb` (`Ask/Leave card-3:`, the inherited `GroupRelayedPostTest.kt` delta, SHA-256 `0d9b983b…`),
  then the step-2 export (`docs/verification/card3-step2/`) of that third commit.
- Core: last-admin handover reaches non-contacts by envelope; the departed phone keeps only already-aired bytes for
  at most two identical retries (design note, "Handing over to a member who is not a contact").
- App: turning on Keep listening on Android 13+ asks for the notification permission with its own request; a refusal
  keeps listening on ("Running, without a notification."); a later allow posts the notification again; Alerts keep
  their own switch and request. Handover hint, waiting note and refusal dialog in English and French.
- Tests and selectors: `docs/verification/card3-selectors.json` (16 behaviours; three protected tests changed, each
  with its reason).

| Check | Who | Status |
| --- | --- | --- |
| `card3.sh static` | builder | **Passed** (C3.1–C3.5b OK) on the final tree |
| `card3.sh step2` (22 frozen mutants, full core, eight storage cases on the early tree) | verifier | Pending |
| `card3.sh mutants` (final tree; mutation sites checked unchanged by text) | verifier | Pending |
| `card3.sh core` (full core; handover selectors RED on the starting code, GREEN now) | verifier | Pending |
| `card3.sh app` (app unit tests incl. `StringsFileTest`, APK permissions, emulator selectors) | verifier | Pending |
| Crypto reviews (cards 3b–3d) | two reviewers | Not started |

Builder development evidence (not acceptance; host JVM outside Gradle, 2026-12-02, final tree unless stated):

- Full core suite: 99 test classes, 987 tests, 0 failures.
- `GroupHandoverTest` against the core main of the third commit `330a67bb`: all 6 tests fail by `AssertionError`.
- Early tree restored from `docs/verification/card3-step2/inputs.tar`: its core is identical to the third commit's;
  the three Ask/Leave classes pass (61 tests).
- The 22 frozen mutants on the final tree's core (whole test folder compiled each time): each one makes its own
  intended test method fail with an assertion (21 `AssertionError`, 1 `ArrayComparisonFailure`); none survives.
- One `card3.sh step2` run inside the builder sandbox ended with Gradle running 0 of 61 tests (rc 1); the sandbox
  blocks all networking, and the same tests pass outside Gradle (above), so this is not counted either way.

## v0.1.3 G3j relayed Ask/Leave body codec, 2026-11-18 — locally qualified, not live integration

**Codec only.** `GroupRelayedControl` implements the approved seven-byte ops 10/11 bodies. No existing production
source, `GroupBody.allowed`, sending/receiving path, UI, persistence or crypto algorithm changed. The codec checks
exact size/version/op, representable roster index and the same nonzero/nonexhausted unsigned epoch range as private
Ask/Leave. Authentication, actual roster/admin/target binding, epoch relation, once-per-epoch response, expiry and
app outbox effects remain caller obligations for the next live-integration slice.

- Observed compile-valid same-API no-op RED: **15 assertion failures / 1 pass** in the new 16-test class, all own-frame
  assertions; **52/52 existing sibling controls passed**. This is not a sealed-predecessor API claim. No live source
  swap/restoration runner was used; the original exit-1 receipt remains preserved.
- Focused **68/68 GREEN**: new codec 16, BoxKey 27, EnvelopeRetry 25. Exact Python `struct` vectors are a second
  implementation by the same author, not independent review. Coverage includes all truncations/trailing bytes,
  every other opcode/version, invalid indices/epochs, unsigned high-bit epochs, array isolation, private-control
  separation and deterministic malformed-input/canonical round trips.
- **14/14 isolated copied-source mutation controls caught**, each by its intended own-frame behavioral assertion,
  with GREEN16 before/restored and unchanged live sources. These cover length/version/op, both index/epoch bounds,
  unsigned conversion, endian/kind confusion and version/target/epoch encoding corruption. No compiler/setup failure
  counts as a catch. Parent source review found no blocker for this codec scope; no independent crypto sign-off.
- Actual hash-matched prepared-v0.1.2 `GroupMember` consumed current codec + real `GroupWriter` ops 10/11 (**96 B each**)
  without events/new receipts, rejected replays, then accepted ordinary text and its receipt on the same sender chain.
  The producer uses the existing test-only raw-op seam: **not GroupPost-produced live Ask/Leave**, routing or state-transition proof.
- Actual maintained **scripts/check.sh returned CHECK_OK**, including `checkApkSize`: Python **337**, full core
  **944/944**, standalone hub-network guard **6**, Linux bridge **24**, build/lint/network/demo/hub distribution;
  **1,678 JUnit variant records / 208 reports / 1,414 unique class/method IDs**, no failures/errors/skips. Raw task
  provenance preserves executed/up-to-date distinctions; these are not 1,678 newly executed distinct methods.
  Source/policy pins matched before/after; no owned descendants survived. Final documentation edits alone follow this gate.
- Unsigned release APKs remain **16,811,384 B arm64 / 14,801,682 B v7**, **byte-identical to G3i**, cumulative
  **14,884 B per ABI** over unchanged prepared-v0.1.2. No ceiling, baseline, signed policy or whole-release allowance
  changed. Five freshly sealed APKs are retained; the minified-debug app APKs changed, while the test APK did not.
  No fresh emulator/instrumentation run is claimed for G3j; the previous G3i Android88 evidence remains historical.
- External receipts: `g3j-red-admission.json`, `g3i-core-g3j-green-v1-20261118T094842.378725Z/`,
  `g3j-isolated-hunt-v1/`, `g3j-compatibility-v1/`, `g3j-parent-source-review.md`,
  `g3j-final-qualification-v1/`, `g3j-app-build-final/`. No push, signing, phone/radio, microphone or physical qualification.

Next: wire actual automatic/manual relayed Ask, bounded original-envelope/list response and non-contact Leave through
core/app persistence/outbox, preserving private-contact fallbacks and the approved authority/epoch/lifetime rules.
The codec does not close that feature, G2–G5 or v0.1.3 release qualification.

## v0.1.3 G3i bounded envelope retries, 2026-11-18 — locally qualified

**Host/emulator development qualification complete; not a signed upgrade or physical release.**
The revised runner-admission queue was followed. Sandbox admission passed 59 cases plus 2 independent parent controls
before the live source swap; genuine designated core assertion RED preceded GREEN. Failed/INVALID attempts remain.

- Focused core **67/67** (Retry 25, PostEnvelope 14, BoxState 15, Announce 13); fresh full core **928/928**.
- Core mutation evidence is **22 distinct controls as composite 21+1**, not a rewritten clean hunt: the full hunt
  rejected the byte mutant's JUnit ArrayComparisonFailure type, despite intended assertion failures. javap confirmed its
  AssertionError superclass; a fresh one-mutant recheck caught it with 39/39 GREEN before/restored. Three independent
  app chain/packet/cap mutants each failed their intended selector; the string-state ComparisonFailure classifier
  rejection is also preserved. No compiler/setup failure counts as a catch. Independent source review found no blocker.
- Fresh Android API 35 arm64 silent emulator: **88 unique terminal passes**, no failures/errors/skips; selectors
  `GroupEnvelopeStorageTest` (14), `GroupStorageTest` (12), `ChatBackupTest` (21), `ArchiveImportTest` (17), `HubPathsTest` (24). Exact built and
  installed APK bytes/source inputs matched. Latest unique-row guard is included. Covers real Vault/SQLite rollback,
  reopen and export exclusion; SENT/HUB/WAITING/in-flight/late acceptance; shared receipt-repair cap; colliding radio/hub
  position; distinct multipart lists; raw FakeRadio byte equality and joined-hub custody, not physical RF emission.
- A real 19-recipient retention row measured **21,539 B encoded / 21,567 B Vault-sealed**; appended retention **5,454 B**.
  SQLite/core reopen preserved the bytes and emitted usable retries. A decrypted chat-copy check includes a selected
  message positive control and excludes own private half, live state/id and retained envelope bytes.
- The actual prepared-v0.1.2 core consumes/drops new ops 8/9 without events/new receipts, rejects both real repeat rounds
  after original consumption, consumes a first-seen retry when the original was missed, rejects the following replay,
  then continues private epoch and ordinary message delivery. These are not op 10/11 or arbitrary missed-epoch proofs.
- **Actual maintained scripts/check.sh returned CHECK_OK**, including checkApkSize: Python 337, standalone hub-network
  guard 6, Linux bridge 24; build/lint/network/demo/hub distribution; **1,662 JUnit variant records in 207 reports**,
  **1,398 unique class/method IDs**, zero failures/errors/skips. Raw task provenance retains fresh/cached distinctions;
  these are not 1,662 newly executed distinct methods. Source and size-policy pins matched before/after the gate,
  with no surviving owned descendants. Final sealed APKs then passed the full Android88 selection with matching installed
  bytes and an empty crash buffer. The three final documentation edits followed qualification; product/test/build inputs
  stayed frozen. The earlier non-size-only gate and all rejected attempts remain separate historical receipts.
- Forced unsigned release APKs: **16,811,384 B arm64 / 14,801,682 B armeabi-v7a**, +2,796 B per ABI over G3h,
  cumulative **14,884 B** over unchanged prepared-v0.1.2 baselines, within the 262,144-B per-ABI whole-release allowance.
  Under decision B, arm64 ceiling rose **16,809,000 → 16,811,384 B (+2,384 B)**; v7 stays **14,821,000 B**. Signed ceilings
  and baselines were not changed. The owner-provided historical visual checker is preserved; an explicit v0.1.3 mode
  verifies the retained prepared-v0.1.2 APK hashes, unchanged whole-release allowance for both ABIs and synchronized
  Gradle ceilings. Seven inert policy controls pass; the real checker refused unsynchronized properties, then passed
  before/after the canonical gate. No historical visual budget was silently replenished. No push, signed build, owner
  phone/radio, microphone, Doze or physical delivery qualification is claimed.
- Raw evidence remains outside Git: g3i-parent-runner-admission.md, g3i-core-mutation-admission.json,
  g3i-composition-tail-v2/, g3i-compatibility-final/, g3i-release-measure-v1/, g3i-size-policy-admission.md,
  g3i-final-qualification-v1/, g3i-android-final/ and g3i-app-build-final/. The earlier g3i-android-green-v2/ and
  g3i-pending-policy-check-v1/ receipts remain. Owned resources are retired after qualification.

## v0.1.3 G3h envelope/outbox and box-key lifecycle, 2026-11-15

**Development software qualification only; no signed upgrade, physical radio or release claim.** The actual
GroupPost-to-AppGroupStore path now dispatches envelopes and durably keeps own box keys. The release plan's G3h
entry records the implementation, concurrent-admin repair, exact counts and remaining protocol work.

- Focused core: 29/29; full core: 903/903. Mutation coverage: 26 distinct controls, composite 25 full-run catches plus
  one repaired-input count-guard recheck; original survivor and interrupted runs are retained.
- Android 15/API 35 arm64 silent emulator, real Vault and SQLite, fake radio/speech: 53 unique terminal passes,
  no failures/errors/skips. Exact whole-class selectors: `GroupEnvelopeStorageTest` (3), `GroupStorageTest` (12),
  `ChatBackupTest` (21), `ArchiveImportTest` (17). New checks cover late transaction rollback, reopened outbox routing
  and a real decrypted chat-copy boundary with an exported-message positive control. Final crash buffer is empty.
- Actual old-core compatibility: ops 8/9 consumed without events/new receipts, replay refused, then private epoch and
  ordinary message delivery succeed. This does not qualify the unbuilt ops 10/11.
- Canonical `scripts/check.sh`: CHECK_OK; 337 Python passes, 1,637 retained JUnit variant records across 206 reports,
  zero failures/errors/skips. Unchanged cached tasks are not claimed as fresh executions.
- Forced release measurement and final gate APKs agree byte-for-byte: unsigned arm64 16,808,588 B; armeabi-v7a
  14,798,886 B. Growth is 3,208 B per ABI for G3h, 12,088 B over the unchanged prepared baseline.
- Source/artifact pins and raw receipts are retained outside Git under `g3h-final-qualification-final/`,
  `g3h-android-final/`, `g3h-final-build/` and `g3h-mutation-admission.json`. Qualification source stayed unchanged;
  this entry and the two linked design/plan records are documentation-only closeout edits.

## Owner recording-enabled update, 2026-11-19

The owner requested removal of screen-capture blocking from the normal app, including release.
`ScreenActivity` no longer sets `FLAG_SECURE`; `SECURE_SCREENS=false` remains in every build
for capture-harness compatibility. This supersedes the older secure-screen policy below.

- Source: local delta on `7b9835d`; no commit, push, production tag or public release.
- Release recording regression: intended assertion failure before the change; **5 release-flag tests passed** afterward.
- Optimized release build and updated minified-debug instrumentation compilation passed. No fresh full-suite or every-screen instrumentation run is claimed.
- Owner-test APK: **0.1.2 / code 3**, arm64-v8a, existing compatible development signing key;
  SHA-256 `1a7981805e0795205081c70fb921d22aba023abe7015b30331059fd90b191428`.
- Installed on Fairphone 3 and Pixel 8 Pro with `install -r`; independently pulled installed APKs matched that hash.
  Both retained their original `firstInstallTime`; neither app was uninstalled or cleared.
- Live Chats windows on both phones lacked `SECURE`. The Fairphone's four-second recording was visually confirmed to show the app.
  Pixel playback/rendered-frame verification remains unclaimed: the initial capture was obscured by the notification shade and discarded;
  later capture guards refused while the app did not hold window focus. Its installed-byte match and non-secure app-window check did pass.
- Local artifacts and delivery receipts: `~/Downloads/phonemesh-recording-update/`.

## v0.1.2 broad emulator run and test fixes, 2026-11-05

**Development software qualification, not a signed release.** Application, core, radio and protocol code are unchanged
by this entry; it records a broader emulator run on the candidate and three fixes it found (two tests, one demo line),
committed as `6d3ab5e174ce388825ccafebb1ad2cea186a1685`.

- Broad silent selection: 66 instrumentation classes, 872 tests, Android 15 arm64 emulator, fake radio and speech.
  Excluded: 7 classes / 16 tests needing real speech, device measurements, the GPU, real-model comparison,
  research reference packs (PackEquivalenceTest) or the local pack server (PackDownloadTest, run separately below).
- Every selected test reached a result: **863 passed, 9 skipped by design** (screenshot and clip exports and a
  frame-rate measurement, which skip themselves unless asked for), **0 failed**. The first run and later reruns are
  layered: every receipt installed the same app APK (SHA-256 `3dada264…`); only the test APK changed, by the test
  fixes below.
- PackDownloadTest against the product's test pack server, bound to loopback only: 7 run, 5 passed, 2 skipped by
  design (they run only when asked to simulate a dropped connection or low storage).
- Found and fixed:
  - `PersonPictureRedTest` still asserted that an old radio chat cannot send text, the rule decision 39 replaced. It now
    asserts only the picture refusals; LegacyRepliesTest covers legacy text.
  - Demo: Sena chose her reply language from the language tag that plain stock-app replies no longer carry. She now
    keeps a tagged text's language and otherwise uses the app's language (demo unit tests 166/166).
  - `ConversationActivityTest#aQuickFingerTapLocksWithoutAFlashOfATip` waited for the app to go idle between touch-down
    and its check. On a slow emulator the 300 ms hold confirmation ran first and showed the tip. The test now presses,
    checks and lifts in one main-thread turn: the class passed 78/78, and restoring the old flashing-tip rule fails it.
- Not product failures: a "System UI isn't responding" dialog holding focus broke clipboard and visibility tests (they
  pass with normal focus); the runner's data clear removes pushed model packs (PackManagerUiTest and SharingTest pass
  15/15 with packs pushed again); `LanguageActivityTest` timed out waiting for an idle main thread while the build host
  was heavily loaded, then passed 10/10 on a quieter host.
- The maintained `scripts/check.sh` passed on the fixed source before commit: Python 337 passed; JUnit **1,507 variant
  result records** (one new demo test), zero failures/errors/skips; most Gradle tasks were up to date, so these are not
  1,507 newly executed methods. The committed tree equals the checked bytes file for file.
- Raw receipts stay outside Git (`v012-broad-red-20261105`, `v012-rest3-*`, `v012-convo-*`, `v012-packs-20261105`,
  `v012-packdl-20261105`, `v012-language-20261105`, `v012-fix-precommit-20261105`). These runs do not qualify physical
  radios, real speech, battery or a release-signed upgrade.

## v0.1.2 legacy text replies, 2026-11-05

**Development software qualification, not a signed release.** The candidate is now schema **23**, version
**0.1.2 / code 3**. This new implementation supersedes the earlier statement that later changes were documentation-only;
the older source pins and receipts below remain historical, not fresh evidence for this routing change.

- Decision 39 is implemented, not deferred: explicit legacy text/replies, plain stock-app text, original node address,
  persistent English/French privacy warning, durable new-send queueing/retry, no private-message plaintext fallback.
- Schema 23 retires pre-upgrade legacy queued/waiting sends without deleting their text; other queues and account
  identity/session material survive. A radio ACK is not presented as delivery to the stock phone app.
- Seven initial new emulator tests: six intended failures and one existing private-route positive control on the original
  implementation, then seven passes after implementation. An eighth adversarial test exposed acceptance of the reserved
  broadcast node; its intended RED was preserved before adding a shared unicast-address guard to all legacy send paths.
  The final affected selection passed **205/205**, with no skips, across LegacyRepliesTest, OldChatsReadOnlyTest, AppCoreTest,
  MailPersistenceTest, GroupStorageTest, ArchiveImportTest, AccountStoreTest, AccountsFlowTest, HubPathsTest and PersonPictureTest.
- The maintained `scripts/check.sh` passed on the changed source: Python checks, JVM checks, Android build/lint/size/network
  boundaries, hub distribution and Linux bridge checks. Its JUnit inventory has **1,497 variant result records**, zero
  failures/errors/skips; unchanged Gradle tasks were cached, so this is not 1,497 newly executed or distinct methods.
  An earlier full-gate attempt caught an overlong warning string; copy was shortened without relaxing the copy rule.
- Raw RED, final emulator and full-gate receipts plus source manifests are retained outside Git under the release
  artifacts, with `legacy-ack-red-20261105`, `legacy-broadcast-red-20261105`, `legacy-final-205-20261105` and
  `legacy-full-green-20261105` labels. Clean-tip binding receipts are recorded in the autonomous release checkpoint.
- These runs used an Android 15 emulator with fake speech/radio. They do not qualify physical stock-Meshtastic
  interoperability, real speech, radio range, battery or a release-signed upgrade. The actual Fairphone is accessible
  but still has v0.1.0/code 1; its installation/data were not modified. Owner update keys, signing and publication remain gated.

## v0.1.2 production candidate, 2026-10-29

**Software qualification, not a signed release.** The software source is
`c02cb4a2a1866daa52e7344fa20e5dbce534c095`; later documentation-only commits do not change
these application inputs. Production version is **0.1.2 / code 3**, schema **22**. The published
`v0.1.2-demo.1` remains a separate pre-release on `fa49a8c`. No main promotion, production tag
or production publication is established here.

### Source and test reconciliation

- Broad silent instrumentation on `232cadb5048735da48226f8e0a403672c809ebfc`: **857 passes,
  11 explicit skips, 868 selected**, with eight real-speech tests excluded. Every selected
  terminal was reconciled; none was missing, extra, conflicting or failing.
- `fa49a8c` changed version metadata and added two release-unit assertions. Both wrong-version
  mutants were caught. The later production delta is exactly three accessible-name assignments
  in `GroupPeopleActivity` and `GroupDetailsActivity`; no wire, storage, group-key or routing
  implementation changed. Capture callbacks and the new qualification class are test-only.
- Two intended missing-description assertions failed before the names were added. The old
  GREEN wrapper expected nine tests although eleven passed; its refusal remains preserved,
  separately adjudicated, rather than rewritten as a product failure or a successful wrapper.
- Each of the three new names was independently deleted. Every mutant compiled and failed
  its intended missing-description assertion: chooser row, member row, recent-history switch.
  All original bytes were restored and hash-checked. Earlier transformation-only failures are
  retained and are not counted as killed mutants.
- Restored-source GREEN passed eleven focused tests. The final secure-build run passed
  **12 tests without skips**: nine `GroupScreensTest` methods, the two new accessibility methods
  (English/French and light/dark), and `ScreenChecksTest.everyScreenIsSecure`.
- The current exact-selector **composite** reconciles **862 passes and 10 explicit skips across
  872 selected tests**. It replaces the affected old selectors with fresh outcomes and adds the
  four new qualification/capture methods. All inherited raw receipts and unchanged source
  hashes were checked. **This is not a fresh whole-suite run.** The original 857/11 R1 result
  remains historical and unchanged; the eight speech exclusions remain.

The ten remaining composite skips are:

- `CaptionClipExport.exportCaptionClips`
- `HelpFrameRate.measureTheHelpPage`
- `HowToClipExport.exportHowToClips`
- `NameClipExport.exportNameClip`
- `PackDownloadTest.lowSpaceIsRefusedBeforeDownloading`
- `PackDownloadTest.resumesAfterTheConnectionDrops`
- `PackEquivalenceTest.candidateDecoderTranscriptsAndTiming`
- `PackEquivalenceTest.singleVariantSynthesis`
- `ScreenshotTour.captureEveryScreen`
- `ScreenshotTour.captureAccountsPolishStates`

### Captures and visual review

**50 expected frames** were captured and pulled: 22 group, 20 backup and eight Updates,
with exact filename sets derived from the capture labels. Both light and dark were reviewed,
including the admin-leave dialog, lower group-details controls and the production Updates-off
screen. The group flow, member actions, recent-history switch and code were compared with the
approved mockup; native scrolling and platform dialogs are not pixel-identical mockups.
No blocking layout/theme defect or ANR overlay was found. Minor existing English plurals such
as "1 pictures are missing" remain; this was not a redesign or full language audit.

The first capture attempt completed groups and light backup, then Updates met a null initial
accessibility root. A bounded wait for the target package's root plus an explicit package
assertion corrected that capture-readiness failure without removing theme or ANR checks.
Updates and dark backup then passed. Earlier passed frames were preserved and hash-matched:
**the capture set is composite across attempts**, not one uninterrupted successful invocation.
Independent light/dark fixtures generate fresh group codes and recovery cards; they do not
prove same-identity theme-toggle equivalence. The group-name image shows a scrollable top of
the form, not every control fitting at once.

Only six reviewed conversation/saved-list/Updates-off fixture frames are used in the README.
Recovery-card and restore-word frames stay out of public documentation, even as disposable
fixtures. The normal secure build was restored and its non-skipped window-flag test passed.

### Canonical build checks and measured unsigned APKs

Directly in the public tree, with Java 17 and Python path injection removed:

```sh
env -u PYTHONPATH -u PYTHONHOME \
  JAVA_HOME=/Library/Java/JavaVirtualMachines/zulu-17.jdk/Contents/Home \
  scripts/check.sh
```

The gate ended **CHECK_OK**: Ruff, 298 Python tests, six network-boundary tests, Android lint,
APK size/network checks, assembly, hub distribution and 24 Linux-bridge tests. Its JUnit
reports have no failures, errors or skips:

| Canonical JUnit task | Tests |
| --- | ---: |
| core test | 773 |
| hub test | 176 |
| radio-ble debug unit | 112 |
| app debug unit | 132 |
| app release unit | 139 |
| app demo unit | 165 |

These are task-specific executions, not a deduplicated cross-variant test count.

| Public-tree unsigned release APK | Bytes | SHA-256 |
| --- | ---: | --- |
| arm64-v8a | 16,795,788 | `a16c5d16d612ef625af199c7b1031893661dd86261a37b0fab8848ebe474b57d` |
| armeabi-v7a | 14,786,086 | `447d30fb0eb054e1c13dc890e1bed08f22622844e1e0496669117e960ec03c48` |

These are **unsigned public-tree measurements**, not signed or isolated-build hashes. Signing
inputs must come from the separately verified corresponding-source-ZIP build; its manifest,
build receipt and artifact checks bind the exact documentation-inclusive candidate. Never
infer byte reproducibility from equal lengths. Owner-signed ceilings remain 16,901,233 bytes
for arm64 and 14,890,111 for armv7; signed values do not exist yet.

### Fresh silent demo check and remaining exclusions

The new arm64 demo APK was over-installed without resetting its existing data and read back
byte for byte. The existing private Market group accepted a fresh typed
**v012 candidate checked** message and visibly showed **Delivered to 2 of 2**; Kofi and Yaw
replied. The sent bubble was above later replies and was checked after scrolling. No demo
crash appeared in the crash buffer. The published demo assets and tag stayed unchanged.

No physical phone, microphone, real speech, real radio, range or battery check was performed.
x86_64 runtime, a clean launcher first-start, the owner's real update-key round-trip, APK
signing and a signed v0.1.1-to-v0.1.2 data-preserving upgrade remain unverified here. Production
updates stay off under TEST-root refusal. Only the owner can supply the offline-signed public
resource pair and sign APKs; a key swap requires a tested commit and entirely rebuilt signing
inputs. Promotion/publication need separate explicit approval.

The sections below are historical records, not claims of current physical qualification.

## v0.1.1 branch (not released), 2026-10-27

**Not a release record.** Emulator only (API 35, software graphics); no phones, radios or microphone were used.

- Full suite on `3f9e5ae` (767 tests, 40 batches): 38 batches pass. `SharingTest` needs two voice packs in the app's
  files folder; with both there it passes (6/6) on `11e3d81`. `PictureLooksTest` does not finish on this emulator:
  `ncnnViewsWorkFromSeveralThreadsAndFromTheWorker` stops the app (SIGABRT in ncnn's OpenMP runtime) and
  `theOneTimeTrialSaysHowFarItIsThenNeverRunsAgain` does not end. v0.1.0 built from its tag does the same on this
  emulator today, and neither file changed since v0.1.0, so this is not a v0.1.1 change; it still needs a check on
  an emulator with host graphics or a phone. The other 29 tests of that batch pass on `11e3d81`.
- On `11e3d81`: `check.sh` CHECK_OK (arm64 16,613,918 B, armeabi-v7a 14,604,216 B unsigned); JVM core 500, hub 89;
  the app classes that use resend timing: MailPersistence, AccountsFlow, History 74; AppCore, HubPaths, HubVoice
  76; PersonChat, PersonPicture, PictureCore 67; ConversationActivity 78.
- Each feature commit had its own `check.sh` and the instrumentation of every class it reaches (progress record
  kept with the owner's receipts). Recovery formats and group keys match independent Python implementations byte
  for byte. Crypto review of recovery, backup, profiles and group keys: **open**.

## v0.1.0 release (rc5) — 2026-10-25

**Released as v0.1.0 on 2026-10-25.** Public certificate `ef8557c6…`; arm64-v8a `0ba276aa9043fa5e656c6644638cb5101b301ab038f62b65eece73a629ceb21b`, armeabi-v7a `e2addcde4134e240749ed81929a6a80eb1d76a20c435ae86757bb444b845303c`. On the API 35 emulator the public APK installed fresh and updated the earlier public v0.1-rc build with its data kept (shallow: that build had only reached first run), and Android verified the add-me App Link against the deployed `assetlinks.json`. rc5 is rc4 plus the owner-approved hub retry recovery (accounts spec decision 24) and documentation.

### Source-bound software evidence (rc5)

- Change: a private message (port 301, not a receipt) that a pinned hub accepted is offered to that same hub again on the sender's normal retry schedule. The hub re-airs the exact stored bytes only on such a request, at most once a minute per packet (recorded in its journal and honoured after restart), never later than three days after first storage. The hub outbox journal is version 2 and reads version 1.
- Hub JVM tests: behavioural REDs first (8/10, then 9/10 intended failures). A read-only review found that restart recovery bypassed the per-packet cooldown; a new test reproduced it (RED) before the fix. Final hub result **76/76**.
- Android: the only classes that reach pinned hub custody (HubPathsTest, HubVoiceTest, HubScreenTest) passed **59/59** on the API 35 emulator after two intended REDs. An earlier run stopped at the 300-second harness limit after 51 passes and no failure; it is not counted.
- Isolated build from the exported rc5 source ZIP: canonical `CHECK_OK` with Python 298, JVM hub 76 / core 437 / radio-ble 112 / app 219, lint, APK size and network boundary.
- Coverage is composite: the fresh rc5 checks above plus the rc4 composite (741 passes + 8 optional skips / 749 selected) for files that did not change. **This is not a fresh whole-suite Android run on rc5 bytes.**
- Development-signed owner-test APK (arm64-v8a) `0aaa231752003f4bed4adf5d05c7fc5a26efcc82aca25cb4089c69fc18b4c53c`, 16,573,369 bytes (1,631 bytes under the signed ceiling), payload identical to the clean unsigned build. Installed without data loss on both owner phones and read back byte-for-byte.

### Physical evidence (rc5)

- **Lost-receipt recovery: PASS** (one owner-approved trial). Fairphone (Android 10, hub Wi-Fi only) → Pixel hotspot relay → rc5 hub with the unchanged pinned identity → Nova → GrosseKatze → Pixel. The hub aired the message once and was stopped before the recipient's receipt arrived. After restart, the Fairphone's own two-minute retry made the hub air the same ciphertext again (fresh radio id). The Pixel showed one bubble (no duplicate) and acknowledged again; the Fairphone showed **Delivered**. The loss was induced by stopping the hub, not by radio conditions. The missed-broadcast case is covered by tests only.
- **Hub Wi-Fi security (confirmed on the Fairphone):** the app's Android 10 Wi-Fi request (WPA2 passphrase) found no network while the hotspot used WPA2/WPA3 mixed mode, and listed it after the hotspot was switched to WPA2-Personal. Owner decision: document WPA2-Personal for v0.1.
- **TalkBack spoken control: not accepted** (owner check, 2026-10-25). With TalkBack on, the recording captured TalkBack's own speech and the send status was not announced (focus moved to Keyboard). Owner decision: known limitation, addressed after v0.1.
- The rc3/rc4 physical results below are historical and qualify rc5 only for unchanged behaviour.

## Previous candidate record (rc3/rc4) — 2026-10-24

**Not release-qualified yet.** Version 0.1.0/code 1/schema 15; the owner phones retain the compatible development signer. Production/public signing and publication remain separate gates. Historical public-signed baseline APKs do not qualify replacement source.

### Source-bound software evidence

- rc2 full3: **739 passes + 8 explicit optional skips / 747 selected**. Its scoped visual review covered 18 affected screens and 12 localized dialogs. These are older-source checks, not new rc3 results.
- rc3: 15 identity-selector JVM regressions, 76 adjacent Android tests, canonical check and isolated corresponding-source build passed. Both owner phones received byte-verified rc3 APK `2dfa0068dad9155a49472de0e19f0b4799986a2671d47030020460abc9afba91`.
- rc3 full4: **735 passes + 8 optional skips + 4 failures / 747 selected**. A SystemUI ANR was observed after the run; it is not a proved cause of every failure. After dismissing it, three original failures passed unchanged. The cover-note test again inspected Chats before RESUMED; its test-only lifecycle wait now retains the original deadline/assertions.
- The subsequent two-class run passed **114/115** and exposed oversized-draft loss after rotation. A deterministic identical-text recommit regression failed against the original input filter. The filter now preserves unchanged replacements without permitting new oversized input; seven focused input/rotation cases passed. The exact cause of the intermittent rotation observation is not proved by that counterexample.
- The repaired runtime passed canonical `CHECK_OK`. Full5 remains **FAILED**: a hub-screen test fake leaked `InterruptedException` during cancellation and aborted its batch. Raw status events included an error/success pair for one selector: **713 unambiguous unique passes, 8 skips, 1 conflicted selector and 26 unexecuted cases / 748 selected**. The earlier raw pass-event headline was not unique-case accounting.
- A new deterministic cancellation-contract test failed against that fake; its test-only repair preserves interruption and throws `InterruptedIOException`, matching production `HubWire`. The entire affected batch plus the new regression passed **38/38**. Exact-selector reconciliation, replacing rather than double-counting the failed batch and verifying unchanged production, yields **741 assertion passes + 8 optional skips / 749 selected**, with none unexecuted. This is complete composite silent coverage, **not a fresh uninterrupted whole-suite pass**. Isolated replacement source-build, physical and public-signing gates remain separate.

### Physical evidence and open gates

On rc3, the Android 10 phone authenticated the pinned **Hub Wi-Fi** route with no direct radio, and its owned private fixture reached **Reached the hub**. Actual Nova LoRa transmission completed. Same-screen automatic reauthentication after a same-pin/data hub restart passed; app-process restart preserved one owned bubble and truthful hub custody. **Recipient Delivered was not established.** These checks precede the later draft-filter repair.

Earlier Bluetooth-hub-only voice produced exactly “Hello from the village.”, reached the recipient with **Delivered**, and passed owner-confirmed clear playback. The earlier longer misrecognized phrase remains a failed exact-transcription attempt. This is not final-candidate Wi-Fi voice or spoken-accessibility acceptance.

Remaining gates include final-source recipient/voice journeys, relevant human security/accessibility checks, final public signing/install/update, source/licence review and hosted-link validation. No phone/hotspot/radio configuration change or weaker TLS verification was used to obtain the scoped Wi-Fi result.

### How to read the historical record

The entries below preserve earlier observations, failed attempts and intermediate builds; their “current”/“latest” wording is local to that historical checkpoint, not the release status above. `private-receipt:`, `private-artifact:` and `private-operator-record:` identify private operator-archive labels, **not public repository paths, public download links or build inputs**. They are not needed to build or run the public checks. Use the checked-in commands in the [README](../README.md) and [publication guide](publication.md). Hardware identifiers are redacted; the checked-in instrumentation policy retains its protected-device fence.

## Historical v8 physical delta — authorized audio and Nova USB hub

Owner authorized microphone/playback and connected Nova by USB; Pixel was available in Phonemesh. Installed Pixel APK SHA256 reverified as28708faa77b975087f1e4702b998c2345f4a26f82892b865c87f6c8a2cb6781d. No production edits/rebuild.

- `accounts-v8-audio1.json`: real Pixel microphone captured the Mac-spoken fixture and produced exactly “The blue bird sings beside the river.” No send; owned draft cleared. Playback MediaPlayer started/stopped/released; a later physical-volume-key trial reached volume3 and unmuted the player. This proves acoustic input and unmuted playback lifecycle, NOT independently measured acoustic-output intelligibility or TalkBack acceptance. Initial silent attempts and ineffective shell volume requests retained. Media volume restored/read back0 using volume-down during fixture playback; permission already granted, unchanged.
- `accounts-v8-usb-hub1/result.json`: actual HubMain opened `/dev/cu.usbmodem2101` and received Nova `<hub-radio-id>`. Pinned local HTTPS `/hello` returned the real hub identity; deliberately wrong pin rejected (curl90); empty mailbox poll returned no mail. Existing JVM/native artifacts are hash-recorded; this is host/serial runtime evidence, not phone-to-hub or over-air-delivery proof.
- Native BLE bridge reached the real CoreBluetooth boundary but reported Mac Bluetooth powered off. It did not advertise. No phone hub enrollment: production enrollment starts a Wi-Fi request as well as BLE, and Pixel hotspot remains protected. Use an available Fairphone as the next hub client rather than switching Pixel networks.
- USB session logs contained boot-time output/reboot counter29, and Pixel direct BLE disconnected. No reset/config/firmware command sent; a serial-open DTR/RTS effect is possible, not proven from a before/after counter. After terminating both exact owned processes, the serial port and18443 listener were unheld; Pixel was normally reconnected to saved Meshtastic8d88 and displayed Radio connected. Do not repeatedly reopen the native-USB radio as a passive probe.
- Full accounts goal remains incomplete: phone hub path, physical account optical alignment, secure unlock, and independent spoken-output/accessibility review remain. Microphone/playback consent and USB enumeration are no longer blockers. No hotspot/network or radio configuration changed.

## Earlier accounts v8 — 2026-10-23 emulator follow-up

`accounts-v8-followup1.json`: Pixel targeted-reply **Delivered**, post-restart safety digest matched, owned PNG removed and stay-awake restored0; Pixel FREE. Camera/Bluetooth retained for ongoing authorized use.

Unchanged polished APK28708faa77b9… additionally passed owned-emulator **real Camera2/image-reader/ZXing/account routing** using a synthetic signed peer image, with exact peer/met state read back via read-only userdebug-emulator SQL. Tampered signature produced the actual rejection UI without changing the contact; valid scan recovered after Back/reopen. Camera released during real emulator sleep and reopened on wake; account-code screen also resumed. No link-intent or decoder-callback injection was used. Initial imagefile-camera input was rotated/cropped; an isolated frame probe identified the fixture problem, corrected by resizing/repositioning the synthetic input only. Earlier inconclusive runs remain preserved.

The emulator does not prove physical optics, secure PIN unlock, radio/hub hardware or microphone/playback. Source and delivered APK hashes unchanged; temporary probe removed and emulator exit verified.

### Earlier scoped polished delivery — superseded where noted above

**Current result:** finite low-risk polish, canonical/affected tests, corrected visual review and data-preserving polished installation are complete within their stated scopes. No whole-goal or public-release qualification is claimed. The exact source manifest still matches. Optical QR alignment, real hub topology, secure screen-off/unlock, fresh audio consent and remaining Pixel coordination are open.

- Local polished APK: `private-artifact:phonemesh/phonemesh-accounts-v8-polished-28708faa77b9-arm64-v8a.apk`, **16,569,273 bytes**, SHA256 **28708faa77b975087f1e4702b998c2345f4a26f82892b865c87f6c8a2cb6781d**, History14, unchanged budget, same development certificate as baseline. Installed-byte equality verified on both physical phones; baseline preserved. Qualification JSON and checksum accompany it.
- Final1 canonical/affected/catalogue PASS is reusable for unchanged production, but its original screenshots remain visually REJECTED (ANR overlay/theme reset). `visual2` readiness failure is retained. `visual3` PASS recaptured177 full +12 polish images and restored secure bytes. Exact177 review union verified; parent reviewed12 polish frames; no blocking visual finding. See `accounts-v8-visual-adjudication.json`.
- On the actual polished APK, both phones exchanged exact owned text bodies with **Delivered** receipts; both retained them after process restart. Reverse Fairphone picture queued under baseline arrived on Pixel after upgrade and showed Delivered on Fairphone. Normal radio retries recovered GATT133/MTU failure without configuration changes. Link identities: Fairphone/GrosseKatze and Pixel/Meshtastic8d88.
- Account-code/secure-window/hub-none screens and scanner open/Back exercised on both. Six safety pictures matched in order; Fairphone retained safety identity after restart. Pixel's extra restart-safety recheck was stopped when an unrelated app took foreground. No further Pixel operations. Receipt `accounts-v8-polished-release-physical.json` preserves harness failures and exact scope; this is not optical scanning or physical-hub proof.
- Pixel secure-test-build isolated tests **46/46** passed with hardware-backed key assertion/KeyInfo level1, protected owner files unchanged, hotspot unchanged and baseline restoration before the later polished update. GREEN5 **111/111** and host policy **119/119** remain separately pinned. Historical666 actual passes/6 optional skips are not a fresh whole-suite result.
- Owned emulator stopped with exit verified; no owned runner or Gradle/Kotlin daemon observed. Generated `.cxx` removed. Fairphone's exact two image fixtures removed, stay-awake restored0, Volume Wake/whitelist preserved. Pixel FREE; its owned fixture and temporary settings await coordination after unrelated foreground takeover. No hotspot/network changes. See `accounts-v8-cleanup.json` and `private-operator-record:accounts-v8-morning-approvals.md`.

### Earlier v8 baseline and intermediate states — superseded by the current result above

Current authority: `private-operator-record:GOAL-accounts-v8.md`. Both phones are now available; older Pixel-unavailable and live-job descriptions below are historical. Pixel hotspot provides the laptop connection and has not been reconfigured. Mycelium terminal `released / guard stopped` was re-read before owned emulator startup; unrelated emulator5592 was left untouched.

- Corrected v7 closure4 is PASS, including light/dark catalogue, corrected screenshots and secure restoration. The three review reports cover exactly the 177 distinct corrected captures with no blocking visual finding. The current source matched that manifest before these v8 physical checks. Earlier closure failures remain preserved; this is not a claim that the entire historical instrumentation suite was freshly rerun.
- Both Fairphone `<fairphone-serial>` and Pixel `<pixel-serial>` now run the **actual optimized corrected release**, installed with `-r` and independently compared against the package path's SHA-256. Signature verified with apksigner. Signed size **16,565,177 bytes**; SHA-256 **`d1ff52c04d5100aaade07692e0f938228577b7630ad34e40753e1e308b9682ca`**. Existing local development certificate, not production distribution signing. Source History14; both pre-install databases were14. No uninstall/reset/data clear. Existing counterpart and owned message history remain visible through the actual release UI; release sandbox prevents an internal DB readback, so no full post-install database-equivalence claim.
- Real optimized-release radio text arrived in both directions. Fairphone outgoing text showed Delivered. Pixel's owned picture arrived on Fairphone and the Pixel picture bubble subsequently showed **Delivered**. Process restart retained the Fairphone's two owned text messages and Pixel's received/outgoing history and picture. Both actual ConversationActivity windows showed SECURE. Secure-test-build transport evidence is kept separate from these release observations.
- Previously pending secure-build sender receipts are now also DELIVERED: Pixel picture22 and Fairphone queued message31. Receipt `accounts-v8-prior-physical-receipt-closure.json`; this does not retroactively make the earlier test build an optimized release.
- Preserved scoped baseline: `private-artifact:phonemesh/phonemesh-accounts-v8-baseline-d1ff52c04d51-arm64-v8a.apk`. See `accounts-v8-release-baseline.json`, `accounts-v8-fairphone-release-smoke.json`, `accounts-v8-release-pair-progress.json` and per-phone pre-install snapshots under `private-receipt:`. The baseline remains **Phase 1 incomplete**, not final accounts-v1 qualification.
- Reverse-picture import remains unresolved on Fairphone. Fresh compressed UI dumps avoid stale observations; a later dump exit137 is retained. The app's Save to Photos succeeded for the owned received fixture, but the file picker did not expose/select either the Download PNG or the new owned JPEG. An existing overlay was observed; interference remains a hypothesis, not a diagnosed app defect. No personal file selected or unrelated overlay setting changed. The exact new exported fixture is tracked in `accounts-v8-owned-extra-fixture.json` for cleanup.
- Pixel isolated instrumentation remains pending: zero physical Pixel tests credited. Corrected UUID-owned fixture cleanup and bounded same-process log reading have passed emulator account classes (14 AccountStore and32 AccountsFlow). Narrow exact-Pixel/exact-one-class/no-arguments policy now integrated;119 host policy tests and Ruff checks pass. Pixel remains protected by default. Idle Pixel is shared with DMaps under Phonemesh priority; status is FREE during emulator work and must be BUSY before physical batches.
- No USB radio serial device was observed on this host. A Mac attached to Pixel hotspot is not the Wi-Fi gateway expected by the current hub client. Real physical hub qualification remains open; do not make Pixel join a hub network. Native/software hub evidence below is not physical proof.
- Safety readiness/failure guards, readable hub-dialog body/buttons, truthful EN/FR hub-refusal copy and camera error cleanup/feedback are integrated, NOT final-qualified. Genuine behavioral REDs are preserved. GREEN5 passed111/111:13 scanner,14 AccountStore,32 AccountsFlow,20 Add/safety,21 hub and11 contact tests, all terminal statuses0 and exact current source hashes verified. Final canonical/catalogue/capture qualification is now running. Earlier camera attempts exposed fixture lifecycle/task reuse failures: the real parent stack plus a distinct cover, explicit transition waits and owned-activity teardown replace premature idle/finish assumptions. Production assertions were retained. Final canonical/catalogue/screenshots, exact optimized release rebuild and physical smoke remain open.
- Actual optimized baseline queued restart is now DELIVERED; reaction is attached to the owned message on both phones; a real targeted reply contains the correct quoted message on both phones (sender Sent at last observation). See `accounts-v8-release-{queued-restart,reaction,targeted-reply}.json`.
- Morning owner-dependent list: `private-operator-record:accounts-v8-morning-approvals.md`. Optical alignment, screen-off requiring owner unlock, audible/microphone checks and disruptive hub topology remain unexecuted. Owned emulator5584 is active; final settings/resource cleanup has not happened.


## Accounts continuation — 2026-10-21 (in progress, not release-qualified)

Authority: `private-operator-record:GOAL-accounts-v6.md`; Fairphone primary. The owner subsequently made Pixel available overnight; avoid competing foreground use with dmaps. Both phones were verified unlocked, powered and awake after authorized stay-awake preparation; Pixel Bluetooth and Phonemesh camera permission were enabled and read back. Original settings/restoration: `private-receipt:accounts-v6-overnight-phone-setup.json`. This is setup evidence, not a new installed candidate or radio-delivery pass.

**Earlier preparation record (superseded by the checkpoint below):** V6 continuation during Mycelium's resource hold: three new PersonChatTest regressions cover incoming-held recovery/redraw without a transmit radio, disconnected startup recovery after late SQLite failure, and disconnected expiry. **Not run**; a source-traced startup scheduling gap remains a hypothesis until the restart test executes. No new product fix or GREEN claim. The owner subsequently supplied the live scheduling protocol: read `~/mycelium-demo-run/SIDELINE.status` JSON before heavy work, use light work and timed 3–5-minute rechecks while `held`, and resume when `released`. The older 09:00 description is not a fixed admission time. At 23:10 CEST the file still reported `held` / `Mycelium DEVICE.busy`, following an actual 180-second foreground wait; no replacement build or emulator was launched. Current policy throttles Gradle/Java/emulator and may pause other processes; preserve healthy jobs. An independent read-only incoming-held review is in progress. Continuation details: `private-operator-record:accounts-v6-waiting.md`; combined prompt: `private-operator-record:GOAL-accounts-v7.md`.

### V7 resumed qualification — 2026-10-22 evening (in progress)

Owner explicitly resumed this session with Fairphone and LoRa radios only; Pixel is unavailable. At 20:54–21:00 CEST repeated SDK ADB discovery found no physical phone, and `/dev/cu.*` exposed no USB radio serial device. Reconnect/unlock was requested; no physical phone, radio configuration or unrelated emulator was changed.

Ownership reconciled: prior jobs exited, no competing Phonemesh writer/emulator found; branch/HEAD unchanged. All 493 source entries and both APK hashes match the fixture-repair manifest. Compared with canonical8/full-suite1, only the six documented test-fixture files differ; production source is unchanged.

Mycelium status reads `released / guard stopped`. Its actual `sideline.py:157,161` writes terminal releases before exit, so a terminal release has no future heartbeat. Corrected only the Phonemesh launcher's agent-added freshness heuristic to accept these explicit terminal reasons while continuing to reject held, unknown, future-dated and stale nonterminal states. Behavioral RED observed; eight admission checks passed, including a throwing child stub proving held refusal. Receipt: `accounts-v7-terminal-release-check.json`. No Mycelium file/process was changed; DEVICE.busy remains observed and is not an exclusive device lease.

Approved Phonemesh_API_35/emulator-5584 cold-booted with silent, non-Vulkan, two-core/2048-MB settings; boot completion and AVD identity verified. `accounts-v7-catalogue-resume.py` completed **3/3**, light/dark/accessibility catalogue and secure-screen checks. Source/APK identity is pinned in its manifest. Full screenshot tour is now running; no capture/restore verdict yet. Physical and optimized-release runtime qualification remain open.

**Count correction:** per-test AndroidJUnitRunner events reveal the historical suite1 total of672 comprised **652 passed,12 failed,8 assumption-skipped**, not660 actual passes. Its JUnit totals included opt-in skipped cases. `accounts-v7-reconcile-silent.py` checks every class#method, unchanged production sources, the exact six fixture-only changes and the exact twelve repaired selectors. With the earlier9/9 repairs plus the new3/3 catalogue results, coverage is **664 actual passes,8 skipped**, not a fresh672-pass run. The eight are caption/how-to/name export, Help frame-rate measurement, decoder/synthesis equivalence, dropped-download retry and low-storage refusal; the latter fault-environment checks still need execution. Full audit: `accounts-v7-silent-coverage-reconciled.json`. Earlier660/672 wording is retained only as historical and superseded by this correction.

### V7 evening execution results (visual/hardware closure still open)

- Full `ScreenshotTour` **1/1**,177 PNGs; source/capture hashes in `accounts-v7-full-capture-manifest.json`. Secure rebuild and install completed; installed SHA256 matches rebuilt secure minified APK `ee8d9aaf37b98fd113ef52a3d8f2e0063f8a8ec0ddf427d9bebbccca15e046d4`, with generated SECURE_SCREENS=true. This rebuilt APK differs from the earlier build's hash; no old byte-identity claim. Read-only visual review is pending adjudication.
- Previously assumption-skipped pack faults **2/2 actual passes**: interrupted HTTP body followed by206 Range request and completed install; low-space refusal at54,517,760 bytes free. Filler removed and free space restored to4,448,055,296 bytes; loopback server shut down. Receipts `accounts-v7-pack-fault-*`. Selected-suite accounting now666 actual passes,6 opt-in skips; ScreenshotTour counted separately. The6 remaining skips are export/performance/equivalence tools, not reported as accounts passes.
- Optimized release (actual release R8 output, not minified-debug): signed with existing local development certificate, installed and byte-matched; cold launch, typed name/colour, own-code generation, hub-none UI, dark-theme navigation and account/code after process restart exercised. Actual AddSomeoneActivity resumed and window SECURE flag observed. No scoped fatal/linkage errors. `accounts-v7-release-smoke.json` records limitations and two transient prior-screen UI dumps; settled final UI confirms restart outcome. No physical, native-upscaler or complete release-only instrumentation claim.
- Signed candidate16,565,177 bytes; SHA256 `97abd26df90c85cf041b71ccb840159f0c369d23761e141a7d60fd3769574762`, under the unchanged16,575,000-byte arm64 ceiling. Local development signing is not production distribution signing. Candidate is in `private-receipt:accounts-v7-optimized-release-candidate.apk`, not final-qualified or delivered.

### V7 hub checkpoint — 2026-10-22 (scoped, not release-qualified)

Handover correction (~17:27 CEST): `proc_2e891de34521` is now exited/killed (-15), not coordinator-resumable. No matching owned runner or Phonemesh AVD process was observed. The9/9 repair receipt survives; the three catalogue checks remain unverified. Owner requested handover instead of further execution: `private-operator-record:HANDOVER-accounts-v7-finish.md` supersedes older live-job wording below. No final-qualified APK or completion is claimed.


Integrated silent/fake emulator baseline: `accounts-v7-integrated-suite1-*` completed35/35 batches,672 tests:660 passed,12 failed. Two additional wrapper failures were false negatives for JUnit's singular `OK (1 test)`; raw receipts retain their actual passes. Real failures: seven old-schema migration fixtures, the foreground-service permission contract, the old-chat row fixture, and three full-catalogue screen checks blocked by a forwarding fixture with only read-only destinations. The dedicated pack server stopped.

Fixture-only repair preserves production code and assertions: reconstruct pre-hub schemas by dropping `hub_cursor` before lowering user_version; expect schema14; include the approved connected-device permission in the exact set; seed historical DIRECT outgoing history without sending new legacy messages; create an accounts destination for forwarding. `accounts-v7-fixture-repair-batch1.txt` **9/9 passed**. The remaining light/dark/secure catalogue checks are in the same frozen run; Mycelium held it during the light check. Process45095 / `proc_2e891de34521` and descendants are coordinator-stopped, not exited. No full-screen or repaired-full-suite pass yet. The corrected suite2 runner accepts exact singular/plural JUnit success markers and passed four small parser checks; it has not run.


**Canonical8 CHECK_OK:** `accounts-v7-hub-canonical8.txt` completes Python/unit/lint/build, unchanged release-size limits and NETWORK_BOUNDARY_OK. Release APK sizes: arm64 16,546,134 bytes; armv7 14,536,436 bytes. Canonical5/6/7 preserve the earlier size failures (16,622,170 / 16,605,814 / 16,592,258 arm64). Final R8 policy enables app/core shrinking and optimization without obfuscation, explicitly retaining JNI, reflective probe and network-callsite boundaries; minified instrumentation retains all project APIs for tests. Release optimized-code runtime smoke remains required; a minified-debug test pass alone does not qualify the optimized release.


Admission correction: canonical4 was aborted/unqualified after a shell separator allowed work past a refused gate. The owned process tree was killed and no matching build process remained. No pass is credited. Replaced the shell guard with `accounts-v7-admitted.py`; five lightweight admission checks passed, including held-state refusal with a child-launch function that throws if called. The launcher preserves prior receipts, rejects stale gate observations and returns before spawning when held.

Canonical continuation: `accounts-v7-hub-canonical3.txt` passed Python184, the6 explicit network-boundary controls, JVM unit tests and Android lint, then **FAILED** the unchanged APK-size gate: arm64 release16,636,638 bytes vs16,575,000 (61,638 over). This is not CHECK_OK; its final network-boundary task was not reached. The previous copy-rule failures were repaired without relaxing the eight-word limit. The network-boundary fixture now matches the four existing approved classes (including the stream TLS engine) and the scanner's SSL-prefix diagnostic, retaining malicious-lookalike negative controls.

Next source-only preparation during Mycelium hold: release shrinking may discard unreachable pure-core members while retaining readable names and no code movement; minified instrumentation explicitly retains the complete core APIs. No ceiling increased. Three controlled hub screen states were added to the light/dark capture registry and accessibility suite; not yet compiled or captured. The isolated full-suite runner `accounts-v7-integrated-suite1.py` preserves per-batch receipts and source identity, checks admission per batch, and reserves ScreenshotTour for its mandatory separate screenshot build. Its inventory is regenerated at execution; no full-suite pass is claimed.


Native bridge continuation: `accounts-v7-native-bridge2.txt` **46/46 passed**, including service-UUID agreement with the actual Kotlin-exported vectors. The native executable compiled. The initial run compiled but crashed in a test that force-unwrapped a weak callback after its lane had ended; the fixture now retains that callback to inject late events and keeps its original queue-bound/reset assertions. No production bridge change was required. Manifest: `accounts-v7-native-bridge2-manifest.json`. This is not real CoreBluetooth/phone transport qualification.


The rebased Wi-Fi/Bluetooth/native/UI candidate is now integrated with History14 preserving the schema13 picture-ID migration. Baseline JVM XML: core **422/422**, hub **47/47**, zero failures/errors/skips. Three initial build failures were compilation/setup defects, not behavioral RED. The admitted Android baseline (`accounts-v7-hub-baseline1.txt`, built by baseline4) ran29 tests with9 failures:8 behavioral failures and1 nested-main-thread test-helper error. Independent source review is retained in the scratch hub-integration-review report; findings are adjudicated in `private-operator-record:accounts-v7-hub-review-adjudication.md`.

Fresh `accounts-v7-hub-green3.txt`: **31/31 passed**, minified app/test builds and network boundary passed. Verified first-contact hub hello persistence; truthful HUB status; partial/failed picture reconciliation; same-pin wire replacement without false cooldown; one failed transport attempt for queued rows; older mailbox catch-up when a new session gains recipient codes; repeated actual Android link-property callbacks retain the published client. Controlled transport tests are emulator evidence, not physical Bluetooth/Wi-Fi proof. The Wi-Fi callback regression uses the emulator's existing Network metadata without joining a network or opening sockets.

The first correction run (`accounts-v7-hub-green2.txt`) retained3 failures: lost-mail reset compared against the catch-up cursor rather than the durable cursor, a linked-status fixture raced an actual automatic poll response, and repeated Wi-Fi properties replaced the client. Corrections passed the31-test rerun. A prior green1 launch was refused by Mycelium before execution (NOT_RUN), not a product failure.

Source/artifact identity: `private-receipt:accounts-v7-hub-green3-manifest.json`. The next roaming baseline (`accounts-v7-roaming-red1.txt`) ran15 tests with2 intended failures: no retry after65 seconds, and the last-screen grace disconnected the retained radio. Roaming now retries missed hub discovery every60 seconds while the service is active, retains/reconnects the radio fallback, cancels retries when disabled and releases the retained radio without a screen. `accounts-v7-roaming-green1.txt` passed **33/33** across the hub/UI/Wi-Fi callback classes, including a real61-second no-retry observation after disabling; build/network-boundary passed. Its manifest is the newer scoped source/artifact identity. Full combined instrumentation, final screenshots, release-size clearance, native bridge exercise, both-phone/radio/hub journeys, final APK and cleanup are still open. No new physical-phone installation or final release claim.

### V7 shared-chat checkpoint — 2026-10-22 (scoped, not release-qualified)

Shared posts now use port303 with uncoloured claimed account names, bounded UTF-8 payloads and consistent text/reply/reaction references; old messages remain readable and old radio-addressed chats remain read-only. Behavioral Android baseline: **9/9 failed** (`accounts-v7-shared-red1.txt`). Integrated focused run: **20/20 passed** (`accounts-v7-shared-green1.txt`). Core JVM **367/367** and hub JVM **24/24** passed; the minified build and network-boundary task passed.

The first affected integration run exposed four obsolete transport fixtures: a send into a now-read-only DIRECT chat, single-packet assumptions after both shared/private sends, and automatic acceptance left enabled for a manually driven failure scenario. Fixtures now explicitly assert refusal of the legacy send, decrypt the real private packet, distinguish ports301/303, and restore manual acceptance for the failure half. Focused repair **4/4**, then affected integration **186/186** (`accounts-v7-shared-fixture-green1.txt`, `accounts-v7-shared-integration2.txt`). Parent verified every source hash in `accounts-v7-shared-integration2-manifest.json` at this checkpoint. Counts overlap; they are not additive distinct coverage.

Hub/Bluetooth/UI composition is staged only, including an explicit schema14 migration preserving schema13 picture-ID reservations. It has not compiled or executed. Full instrumentation, screenshots, size clearance, physical journeys and final artifact remain open; no phone update or final-release claim.

### V7 messages/pictures checkpoint — 2026-10-22 (scoped, not release-qualified)

Pending requests, durable single-flight hello retries, crossed-link/provenance refusal, recovery notices and v2 pictures are integrated. Pending regressions previously reproduced **12/12 failures**, then passed **12/12**. Two picture wire-ID reuse regressions reproduced **2/2 failures**. Schema13 now reserves each outgoing picture ID in a per-account 8192-byte bitmap, transactionally with the picture/outbox; deletion does not release IDs, migration retains existing outgoing IDs, failed commits roll reservations back, and exhaustion explicitly refuses.

The six focused ID tests passed **6/6**. The first broader run exposed a fresh-piece expiry defect: Android string-bound parameters give `MAX(at) < ?` the wrong SQLite comparison type. The query now casts the bound deadline to INTEGER. A small desktop SQLite reproduction confirms the type mismatch; the actual Android rerun verifies the fix. Test-only failures were repaired separately: JDK shuffling avoids helpers stripped from the minified APK; the orphan fixture stays inside the actual twenty-packet ratchet window; fresh-session fixtures reconnect their fake radio and preserve its acceptance policy.

Fresh `accounts-v7-picture-id-green2.txt`: **6/6**. `accounts-v7-step13-integration2.txt`: **117/117**, no failures or harness timeout. Tested source hashes and run details: `private-receipt:accounts-v7-picture-id-run2-manifest.json`; parent compared every recorded source hash before this checkpoint. This is emulator evidence with controlled transports, not real phone/radio/hub delivery.

The earlier canonical `accounts-v7-picture-id-check1.txt` is **FAILED**, not CHECK_OK: Python184 passed, but the release arm64 artifact measured 16,581,798 bytes against 16,575,000 (6,798 over). No ceiling was raised. The subsequent minified build/network-boundary check and emulator run passed; they do not clear the release-size gate or establish a fresh complete canonical pass. Shared-chat and hub integration, final full UI/screenshots, physical journeys and final APK delivery remain open.

### V7 setup/Help and instructional pictures — 2026-10-22 (scoped emulator qualification)

Added the ADD guide step before HELLO, persistent completion inferred from existing contacts, and an unnumbered Add someone card for completed legacy guides. Opening the code screen alone does not complete the step. Help preserves its old group indices and appends the four approved accounts scenes. EN/FR labels use app resources; safety includes both matching confirmation and stranger/cat→fish/red-cross rejection. Accept still opens SafetyActivity; the animation's later conversation is illustrative, not an automatic send.

Behavioral evidence: setup **5/5 RED** before implementation; animation registry **4/4 RED** before integration. Initial canonical check passed Python184/core333/debug106/release111/radio112. Initial affected emulator batch completed **96 tests, one failure**: the capture helper expected the short last Help section to scroll beyond Android's maximum. The helper now asserts the clamped target plus a fully visible heading; all four targeted Help/registry checks passed. Other95 tests in that first batch passed.

Actual Android action-frame inspection found two drawing defects inherited from the mockup: the incoming finger missed its link and the travelling link was hidden by the receiving phone's later paint layer. Rendered-pixel regressions produced **2 tests/2 failures**, then the corrected drawing/tip position passed **4/4** accounts-renderer/reduced-motion checks (`accounts-v7-howto-visual-{red,green}.txt`). All **40** EN/FR action frames have now been inspected:30 unchanged frames byte-match their earlier inspected exports;10 corrected link frames were inspected anew. Export suffix52 corresponds to `.53f` due to Float truncation; the complete40-file set was verified against exact Float arithmetic.

Post-fix `accounts-v7-setup-howto-final-check.txt` completed **CHECK_OK**, Python184/core333/debug106/release111/radio112, zero XML failures/errors/skips. Job `proc_45dc96781a50` correctly refused its next phase during Mycelium CERT hold. After the morning resume, the final focused batch passed **98/98** (`accounts-v7-setup-howto-final-focused.txt`); all six setup/Help light/dark captures passed and were visually inspected (`accounts-v7-setup-howto-capture.txt`, `accounts-v7-setup-howto-captures/`). New-guide step4/5 and legacy unnumbered card are distinct; the final Help heading and all four instructions remain readable. Secure emulator APK was restored and independently byte-matched: SHA-256 `2a3c92d8c40f7e20f3995987488c83332fa8f365a095ee696a62537bc1ddc69e`. Source/capture manifest: `accounts-v7-setup-howto-qualified.json`. This closes the setup/Help/how-to slice on the emulator only; no physical or final integrated accounts-v1 qualification is implied. The earlier source-only review missed two rendered defects, corrected and regression-tested above.

### V7 navigation/contact details checkpoint — 2026-10-22

Chats **+** now opens Add someone with or without heard radios, rather than creating old DIRECT chats. Navigation RED **2/2 failures** → **11/11** including the existing add-screen class. Contact details adds the person's name/colour/met marker, safety navigation and local persisted voice choice. Incoming PERSON playback uses that choice; own messages, drafts and untrusted shared-chat identities do not. Selection is silent and updates only the contact voice column; missing packs retain the preference and give an explicit fallback notice.

Contact RED **7 tests/6 failures** → expanded **13/13**, including secure/accessibility and screen-registry checks. A rapid safety return exposed a stale marker; AppCore now notifies observers for safety decisions. `accounts-v7-contact-integration.txt` passed **200/200** across seven UI/core/accounts classes. Independent source review `deleg_20c4605b` then found that a mismatch warning disappeared when SafetyActivity finished. Parent reproduced **1 test/1 failure** (`accounts-v7-contact-warning-red.txt`) and kept the comparison open after mismatch. The post-fix contact/add/safety set passed **20/20** (`accounts-v7-contact-warning-green.txt`). The 200-test run predates this one-line fix; it is not represented as a fresh 200-test rerun.

Fresh post-fix `accounts-v7-contact-final-check.txt`: **CHECK_OK**, Python **184**, JVM core **327**, app debug **106**, app release **111**, radio **112**, zero failures/errors/skips. Release sizes: arm64 **16,557,278 bytes**, armv7 **14,547,580 bytes**, no budget change. `accounts-v7-contact-final-capture.txt` passed **1/1**, exactly **eight** contact/header/mismatch light/dark captures. Parent inspected all eight: selection/fallback labels and the safety warning are legible without clipping. Captures copied into `docs/screenshots-phase3`; secure emulator APK restored and independently byte-matched. Source/artifact/capture identities: `private-receipt:accounts-v7-contact-qualified.json`.

This is a scoped emulator checkpoint, not final accounts v1 or a physical/audio/radio qualification. Setup/Help, remaining message transitions, shared names, hubs, approved how-to porting and final combined/device gates remain open. No new phone install or final APK delivery.

### V7 expiry review corrections — 2026-10-22

The owner invoked `private-operator-record:GOAL-accounts-v7.md`; live Mycelium JSON remains the admission authority. Post-expiry identical-packet resurrection was reproduced at exact expiry and after sweep/reopen (`accounts-v7-expiry-red.txt`, **2/2 failed**). History11 adds bounded observed-code/original-deadline metadata; the initial fix passed five focused tests and **129/129** seven-class tests. Independent read-only review then identified same-code migration and full-queue admission gaps: `accounts-v7-review-red.txt` **6 tests / 4 failures**; corrected migration/clamping and admission ordering passed `accounts-v7-review-green.txt` **6/6**. Session read and hold/pruning now share a transaction. The fresh seven-class run subsequently passed **135/135** after adding repeated-identical-QR retention coverage, with no failures/timeouts (`accounts-v7-held-final.txt`). Canonical post-v11 `accounts-v7-held-final-check.txt` passed **CHECK_OK**: Python184; JVM XML core327/app-debug106/app-release111/radio112, zero failures/errors/skips. Release sizes: arm64 **16,555,142 bytes**, armv7 **14,545,444 bytes**. Source aggregate and exact unsigned artifact hashes are in `private-receipt:accounts-v7-held-qualified.json`. The incoming-held slice is qualified on the emulator; remaining accounts UI/messages/hubs, final screenshots and physical candidate remain open. No phone update or final artifact delivery yet.

Ciphertext remains capped at ten/contact and one day. Minimal local contact↔observed-code↔deadline metadata can persist while the code remains recognized, bounded by the ratchet recognition set and pruned on state commits/fresh QR. It is not a permanent growing digest log and is not proof of authenticity. Active injection can still consume unauthenticated capacity. Newly received authentic packets remain deliverable after expiry. Disposition and receipt links: `private-operator-record:accounts-v6-held-review.md`; current continuation: `private-operator-record:accounts-v6-waiting.md`.

### Earlier incoming-held checkpoint — 2026-10-22

The interrupted v5 slice now has executed evidence. `accounts-v6-held-timers-red.txt` reproduced **6 tests / 4 failures**: disconnected startup recovery and expiry maintenance after FAILED, UNCONFIRMED or acceptance-storage failure. Mycelium paused the host collector while Android finished; after release it resumed naturally and saved the complete receipt. No SIGCONT or duplicate runner was used. AppCore now attempts recovery immediately after construction, rearms local maintenance after radio failure, and backs off five seconds before retrying after storage refusal. `accounts-v6-held-timers-green.txt`: **6/6**. `accounts-v6-incoming-held-green.txt`: **124/124** across seven accounts/persistence classes, with no failures or harness timeout. History v10 migration/rollback/key-arrival coverage passed in this set.

Fresh post-fix `accounts-v6-held-timers-check.txt`: **CHECK_OK**. Python **184** passed; XML counts core **327**, app debug **106**, app release **111**, radio-ble **112**, all failures/errors/skips zero. Release sizes: arm64 **16,554,282 bytes**, armv7 **14,544,584 bytes**; no ceiling changes. Exact source digest, counts and unsigned build hashes: `private-receipt:accounts-v6-held-qualified.json`. This qualifies the exercised slice, not final accounts v1, signed release, screenshots or physical installation. No phone was updated. Post-expiry identical-ciphertext re-admission remains an explicit review/contract boundary; `private-operator-record:accounts-v6-held-review.md` distinguishes it from the reproduced timer defects. Remaining feature, full-tour and real-device requirements are still open.

### Historical interruption: incoming-held storage (then unverified)

The next slice adds bounded incoming ciphertext storage, expiry/recovery, atomic authenticated consumption and History **v10** migration. Its new core/instrumentation gate was interrupted: `accounts-v5-incoming-held-core.txt` reached `:core:test` but has no completed verdict; instrumentation never started. Live process evidence showed a separate Mycelium overnight command sending STOP to Phonemesh/Gradle processes. No bypass was attempted. Only this task's owned processes were terminated, and their exit was verified. The new source is **not qualified**, no new phone APK was installed, and the Fairphone remains on the verified v9 checkpoint below. Resume details and exact ownership/evidence: `private-operator-record:accounts-v5-incoming-held-blocked.md`. Verification requires resolution of the shared-resource pause; this is not a product-test failure or proof of insufficient machine capacity.

### Latest verified checkpoint

- `accounts-v5-pacing-green2.txt`: **112/112** emulator tests across AccountsFlowTest, MailPersistenceTest, PersonChatTest, AccountStoreTest, AppCoreTest, HistoryTest and AddSomeoneScreensTest. Accounts sends wait for the asynchronous acceptance callback; rejection, reconnect ordering and early/late SQLite failures retain the exact retry packet. `AppMailStore.markSent` now updates outbox and bubble in one transaction. Unknown acceptance is shown as **Unconfirmed**, not a claim that nothing was sent. `accounts-v5-pacing-check.txt`: fresh **CHECK_OK**, including builds, lint, network boundary and size checks. These checks precede the subsequent screenshot-test-only repair.
- Fairphone `<fairphone-serial>` (FP3): data-preserving checkpoint installation, pulled installed APK byte-matched to `private-artifact:phonemesh/phonemesh-accounts-v5-checkpoint-e28ef46ae1f7-arm64-v8a.apk`; SHA-256 `e28ef46ae1f7c419e2794d1377884bf879042b8e53e3b40278666a5e6483faf7`, 19,544,117 bytes. Install receipt: `accounts-v5-fairphone-install.json`. No uninstall, data clear, radio reconfiguration or Pixel action.
- `accounts-v5-fairphone-keys-qr.txt`: **19/19** physical-device tests (seven AccountStore methods plus AccountsFlowTest). Silent isolated key-storage/session/QR logic checks, not camera scanning or two-phone exchange. The log-clearing test was deliberately excluded. Both the platform identity path and sealed fallback were exercised; this does not claim hardware-backed P-256 availability on this phone.
- After the owner unlocked the Fairphone, rechecked `showing=false`, FP3 identity and the installed SHA-256. Cold-launched ChatsActivity successfully; existing history opened, database header reads **v9**, and the UI subsequently reported **Radio connected**. Settings → Show my code opened AddSomeoneActivity, with My code / Scan a code controls and a laid-out code image. Returned to Chats and rechecked Radio connected. Read-new-messages-aloud was already OFF; it was not changed. No microphone, audible playback, QR scanning or messages were used. This proves native navigation and a connected UI indication, not real packet pacing/delivery. The current New private chat button still opens the legacy Radios heard picker; the approved accounts/old-chat transition is not finished.
- Screenshot repair: `accounts-v5-capture-repair2.txt` **1/1**, exactly ten named captures; secure-build restoration exited 0. Visually reviewed all ten: eight repaired/theme-counterpart images and calendar/clock dialog regressions. The four formerly rejected captures are now settled and correct; eight images were copied into docs, with previous files preserved and hashes in `accounts-v5-capture-repair2/accepted.json`. Help waits for measured layout and checks scroll position; capture waits for layout/transition completion without requiring activity focus (dialogs legitimately own it). This closes the earlier capture-review blockers, not a fresh full tour. Remaining incoming-held bounds, feature steps, combined gate and final APK remain open.

### Earlier checkpoints (superseded where noted above)

- Prior interrupted integration: 26 passing batches / 439 exact tests, one picture batch timed out. `accounts-v5-picture-no-vulkan.txt` recovers `PictureLooksTest,PictureMakerTest`: **17/17** with emulator Vulkan disabled, unchanged assertions. This does not qualify the original Vulkan path or physical GPU behavior.
- Screenshot tour: `ui-screenshots.txt` **1/1**, capture and secure-build restoration exited 0. All ten old/new comparison sheets inspected. `private-receipt:accounts-v5-visual-review.md` identifies four transient/incorrect captures still requiring repair; screenshots are not yet fully accepted.
- Persistence first checkpoint: two core regressions failed because refused commits published uncommitted packets/content; four SQLite/reopen tests failed because content was not durable or held payloads were deleted before replacement. Implemented explicit commit/refusal, atomic incoming content/ack/session projection, atomic held-to-outbox replacement, checked session SQL writes and atomic reply-reference attachment. `accounts-v5-commit-core-green.txt` / XML: **14/14**. `accounts-v5-persistence-green3.txt`: **18/18** across MailPersistenceTest, PersonChatTest and AccountStoreTest. Two earlier green-attempt build failures are preserved (cross-module smart cast and stale test-store signature); neither is test evidence.
- Next regressions: `accounts-v5-receipt-core-red.txt` has **16 tests / 2 failures** (fixed delay; receipt deadline lost on commit failure). `accounts-v5-receipt-red.txt` has **17 tests / 6 failures** (restart deadline/recovery, receipt loop, unauthenticated code-only replay, graceful incoming/outgoing storage errors). The late-delivery SQL rollback test passed. Fixes are under integration, not covered by the earlier 14/18 checkpoint.
- Receipt follow-up: `accounts-v5-receipt-core-green2.txt` and current XML record **327/327 core tests**, zero failures/errors/skips. `accounts-v5-routing-red2.txt` ran **31 tests / 3 failures**, exclusively the newly added manual-retry, planned-person-send and restart-status regressions; the other **28 passed**, including the full-ledger refusal/expiry test, History v7 migration and old-chain receipt replay after reopen. Earlier attempts preserve missing core-test imports and minified fixture-helper linkage errors; these were fixture/build failures, not product RED.
- Routing checkpoint: `accounts-v5-routing-green2.txt` **86/86**, zero failures/timeouts, across MailPersistenceTest, PersonChatTest, AccountStoreTest, AppCoreTest and HistoryTest. Verified byte-identical manual retry without resealing, atomic plan/message/outbox promotion through the accounts port, and retention of truthful WAITING status for durable outbox/held work. A late SQLite outbox failure followed by AppCore restart preserved the plan and session. The previous 86-test attempt had one fixture race: reconnect posts its drain, so the test now waits for that callback without injecting another radio/user event. Fresh-QR replacement is the next reproduced boundary; Bluetooth acceptance/pacing remains outstanding.
- Fresh QR replacement: `accounts-v5-qr-red.txt` reproduced refusal to replace an advanced session (**10 tests / 1 failure**). `accounts-v5-qr-green.txt` passed **96/96**; `accounts-v5-qr-green2.txt` passed **97/97**, adding a late SQL-trigger failure/reopen check. Fresh scans now atomically install a new session, retire old retry/held/receipt work without deleting chat history, and reject old prepared writes using an exact predecessor comparison. Repeating the same QR showing does not rewind an active session. On injected failure, contact name, sealed session, ACK, held work, bubble status and exact retry ciphertext all survive reopen unchanged. `accounts-v5-qr-core-green.txt` plus XML: **327/327 core**, zero failures/errors/skips. Independent source review found a non-consecutive QR-rescan key-reuse path (A1/B1 → A1/B2 → A1/B1). Parent reproduced it in `accounts-v5-qr-reuse-red.txt` (**12 tests / 1 failure**), then bound each in-memory local showing to one start per person: a conflicting peer showing retires that local private key and requires showing a fresh code. The guard has the same lifetime as the private key; restarting discards both. `accounts-v5-qr-reuse-green.txt` passed **107/107**, including scanner screens. The subsequent asynchronous-account-write work is under verification: two new pacing/rejection tests reproduced failures (`accounts-v5-pacing-red.txt`, **2/2 failed**); prior return-from-send success had marked messages SENT prematurely. Fresh `scripts/check.sh` completed `CHECK_OK` (`accounts-v5-reliability-check.txt`): Python 184 passed; core 327, app debug 106, app release 111, radio-ble debug 112, all XML failures/errors/skips zero. Debug/release/minified builds, lint, network boundary and APK-size gates passed. Measured release APK sizes: arm64-v8a 16,550,694 bytes; armeabi-v7a 14,540,996 bytes. This does not replace the full instrumentation/screenshot or physical-device gates.
- Current History is **v9** (v8 durable receipt/replay ledger, v9 QR-start identity); migration and new paths have emulator evidence only. Never install an older History version after this candidate. A pending receipt is retained as byte-identical outbox work until transport acceptance. Real asynchronous BLE acceptance/pacing remains separate outstanding work; synchronous API return is not hardware proof.
- SessionState v2 retains skipped-packet chain tag/counter through storage, with v1 decoding retained. A legacy v1 skipped key's identity can be recovered only when its code is provable in the bounded current-chain scan; old-chain metadata that v1 never saved is refused, not invented. This is a legacy recovery limitation, not a wire-format change.

## Current result

The final hardening APK was built, tested and installed on the Pixel 8 Pro. The APK pulled back from the phone matches the built artifact byte-for-byte (SHA-256 below). The optional English and French Whisper Base packs were built from verified local assets without network access during assembly and copied to the phone's `Download/Phonemesh` directory. They remain optional; the user's existing Tiny pack and selection were not replaced by the benchmark.

## Implemented

- Stable French connected/disconnected banner, separate operation feedback and optional raw diagnostics.
- Explicit last-radio reconnect; no automatic reconnect or message replay.
- Per-packet SUBMITTING / QUEUED / ACKNOWLEDGED / FAILED / UNCONFIRMED states. ACKNOWLEDGED means a correlated acknowledgement from the destination radio, not human reading or playback.
- Routing parser requires explicit error_reason; route discovery and empty payloads cannot masquerade as ACKs. Destination/local-node/request-ID correlation; unrelated errors cannot terminate pending sends.
- Duplicate/invalid IDs rejected; per-send expiry; delayed callbacks cannot turn expired sends into acknowledged ones. Disconnect invalidates pending sends without replay. Pre-write failures emit an observable status even before tracking begins.
- Radio readiness requires local node identity and hop configuration. Routine drain/scan diagnostics do not replace the readiness banner.
- Tiny/Base model selector with per-language preferences, backward-compatible Tiny metadata, and SAF import starting at the filesystem provider's Download/Phonemesh folder.

## Actual gates

| Gate | Result |
|---|---|
| Python tests | 130 passed |
| Ruff (`src tests`) | Passed |
| Android JVM tests | 49 passed: core 10, radio-ble 39; no failures/errors/skips |
| APK + Android-test APK + Android lint | Passed |
| Final emulator instrumentation | 7 passed: UI status/delivery/model selection, permission/app boundaries, actual offline native speech |
| Silent Pixel Tiny/Base instrumentation | 1 passed, exactly 12 real inference calls |
| Paired benchmark input identity | All six Tiny/Base input PCM SHA-256 pairs match |
| Installed APK equality | Verified by pulling phone APK and comparing SHA-256 |
| Internet permission | Absent from final APK |
| Base ZIP copies on phone | SHA-256 equals the local packs |

Final APK: `android/app/build/outputs/apk/debug/app-arm64-v8a-debug.apk`

SHA-256: `fb2e4a141b0b1f4a665fa4a4d6729a17d079fda56573d7a7250de72502f6d953`

Rollback APK: `private-operator-record:known-good-phone-before-hardening.apk` (previous user-tested build).

## Tiny versus Base: small synthetic-input pilot

Run on the real Google Pixel 8 Pro, CPU / 2 threads, with local Piper-generated input. Four distinct sentences (two English, two French), with quieter variants of two sentences, produce six paired inputs and twelve decodes. Input is generated once and reused byte-for-byte for both recognizers. No microphone or speaker was used. The app has no Internet permission.

| Language | Model | Word errors / reference words | Observed median decode |
|---|---|---:|---:|
| English | Tiny | 0 / 30 | 0.53 s |
| English | Base | 0 / 30 | 0.90 s |
| French | Tiny | 10 / 24 | 0.61 s |
| French | Base | 6 / 24 | 1.51 s |

Base reduced aggregate French errors in this small sample, but did not fix French recognition. Both models still mistranscribed the sentence about the mesh node. On the other French sentence Base introduced `ce site` for `ceci`, while Tiny repeated an ending. There is no evidence here that Base resolves the user's natural-English microphone difficulty.

These are synthetic convenience samples, not a natural-speech accuracy benchmark or a latency qualification. Quiet is amplitude attenuation, not background noise. Timing is a single bounded run with mixed first/subsequent decodes; do not infer a broad speed law. Recommendation: retain Tiny as the default, offer Base for deliberate comparison, and obtain natural speech evidence before changing the default.

CSV reports:
- `docs/speech-comparison-summary.csv`
- `docs/speech-comparison-samples.csv`

Detailed result: `private-operator-record:android-speech-comparison/pixel-results.json` (transcripts, input hashes, load/decode times, RTF, process PSS).

## Physical evidence and open boundaries

The earlier user-operated baseline demonstrated phone-local STT and TTS, phone→BLE→GrosseKatze→LoRa→Nova text reception, the reverse reply in the phone inbox, and user-triggered local playback. That baseline predates the new ACK/reconnect implementation.

**The updated physical ACK/reconnect path has not been retested.** The phone was locked during the hardening pass; no attempt was made to unlock it, activate its microphone/speaker, or send new radio traffic. An unlocked, explicitly confirmed send/reconnect check is still required. The first historical phone-send failure remains unknown; this implementation makes subsequent failures observable rather than proving that historical cause.

The independent UI reviewer failed before reviewing code (provider HTTP 400, unsupported `reasoning_effort`). Parent review and executable tests were completed; no independent-review pass is claimed.

Delivery rows/inbox are session-local, not durable message history. Broadcast has no destination acknowledgement. This remains a debug/test build, not a reliability-qualified release. Natural microphone comparison, native-speaker French listening review and broader RF reliability testing remain unperformed. Model redistribution notices are included, but public-release legal clearance and the project's AGPL decision remain separate.

## Receipts and cleanup

- `private-operator-record:android-hardening-final-receipt.json`
- `private-operator-record:continuation-final-build.log`
- `private-operator-record:continuation-final-emulator.txt`
- `private-operator-record:android-speech-comparison/pixel-instrumentation.txt`
- `private-operator-record:android-speech-comparison/base-pack-sources.json`

The Phonemesh emulator was shut down. The phone's instrumentation-only APK and benchmark scratch model ZIP/WAV inputs were removed; the production app, installed user packs, Download ZIPs and benchmark result JSON were retained. No commits or radio configuration/key changes were made.

## Phase 3 sub-project 1 size measurements

| Step | arm64 release APK | dex total | note |
| --- | --- | --- | --- |
| baseline (before Task 2) | 34573669 bytes | 7416288 bytes | `classes.dex` + `classes2.dex`; 40 `.proto` files packaged (491937 bytes) |
| protobuf-javalite + no .proto | 33557866 bytes | 4967760 bytes | single `classes.dex`; 0 `.proto` files packaged |
| R8 release | 32247146 bytes | 738108 bytes | single `classes.dex`; 0 `.proto` files packaged; minified debug instrumentation 7/7 pass |
| ARM-only + compressed native libs | 12240298 bytes (armeabi-v7a: 11283062 bytes) | 738108 bytes | `useLegacyPackaging = true`; ABI splits `arm64-v8a` and `armeabi-v7a` only, no universal APK; budget gate `:app:checkApkSize` (12700000 / 11700000 bytes) |
| installed size (arm64 debug APK, emulator) | n/a | n/a | legacy packaging true: 14909084-byte APK, 45792 KB under `/data/app` (14564 KB `base.apk` + 31220 KB extracted `lib`); legacy packaging false: 33954980-byte APK, 33164 KB under `/data/app`. Compressed native libs cost about 12.6 MB of extra installed storage and save about 20 MB of download. |

armeabi-v7a: see the Fairphone 3 measurements below (32-bit process on a 64-bit phone); v7a APK not distributed until measured on a 32-bit phone.

The `minifiedDebug` build keeps only the specific `kotlin.*` stdlib classes the androidx.test runner and the test sources reference (`android/app/proguard-minified-debug.pro`); new test code that uses other stdlib classes needs an entry there.

### Final measurements on HEAD (Task 16, 2026-10-06)

Built from `74ad921` plus the measurement test `DeviceMeasurementTest`. "Before" is commit `e0ea58f`, built in a temporary worktree. The emulator `Phonemesh_API_35` is arm64 (Apple Silicon host), so the arm64-v8a APKs stand in for the plan's x86_64 ones on both sides. Receipts are `private-receipt:task16-*`; the host-side sampler is `private-receipt:task16-measure.py`.

| Item | Before (`e0ea58f`) | After (`74ad921`) |
| --- | --- | --- |
| arm64-v8a release APK (download) | 34573669 bytes | 12270750 bytes |
| armeabi-v7a release APK (download) | 24924009 bytes | 11313514 bytes |
| Installed app on the emulator (`du -sk` of the app's `/data/app` dir) | 34308 KB (debug, libs left in the APK) | 45944 KB (debug), 45284 KB (minifiedDebug; libs extracted, 31220 KB) |
| English speech download | 85505570 bytes (one combined pack) | 74115322 bytes (engine 60136101 + voice 13979221) |
| French speech download | 77652402 bytes (one combined pack) | 66470695 bytes (engine 60136101 + voice 6334594) |
| Second language download | 77652402 or 85505570 bytes (a full combined pack) | 6334594 (fr) or 13979221 (en-US) bytes (the voice only) |
| First install, arm64 APK + English | 120079239 bytes | 86386072 bytes |
| First install, arm64 APK + French | 112226071 bytes | 78741445 bytes |
| Unpacked English speech data | 140988453 bytes | 123841942 bytes (engine 103611006 + voice 20230936) |
| Emulator cold start, median of 3 (`am start -W` TotalTime) | 545 ms (545, 574, 499; debug) | 597 ms (597, 494, 619; debug); 546 ms (546, 525, 576; minifiedDebug) |
| Emulator peak RAM during `NativeSpeechTest`, median of 3 runs | 332509 KB (318052, 352857, 332509; debug) | 267382 KB (265527, 267382, 344981; minifiedDebug) |

Pack ZIP sizes: `engine-whisper-tiny-1` 60136101 bytes, `engine-whisper-base-1` 93630372, `voice-en-US-ljspeech-1` 13979221, `voice-fr-siwis-1` 6334594 (`task16-sizes.txt`, with SHA-256). These four are the catalog and are published at `https://github.com/Tranquil-Flow/phonemesh-packs/releases/download/packs-1/`. `voice-en-US-lessac-low-1` (13885501 bytes) was built for comparison only; it is not in the catalog and not published, because the licence of its training data forbids redistribution. Release APKs were re-measured by `scripts/check.sh` on HEAD (`task16-check.txt`, `APK_SIZE` lines). The release APK is unsigned and cannot be installed, so installed size is measured on the debug and minifiedDebug builds.

How to read the speed and memory rows: cold start on the emulator moved by less than its run-to-run spread (494 to 619 ms), so no change in either direction is claimed. Peak RAM is `dumpsys meminfo` `TOTAL` PSS sampled every 0.5 s while the test ran, so a short peak can fall between samples; one "after" run reached 344981 KB. The test is the same round trip (synthesize then transcribe English, then French) on both sides, but the packs differ (one combined pack per language before; engine plus voice after) and the build types differ: the baseline test APK targets `debug`, the current one targets `minifiedDebug` (`testBuildType`).

#### Fairphone 3 (real low-end phone)

Owner-authorised test phone: Fairphone 3 (FP3), Android 10 (SDK 29), Snapdragon 632, 3.6 GB RAM, ABIs arm64-v8a and armeabi-v7a. HEAD minifiedDebug build. No microphone, playback, radio or Bluetooth use; synthesis goes to samples only. Each run of `DeviceMeasurementTest` installs the engine and the en-US ljspeech voice, synthesizes "This is a radio test. Meet me at the library." once with zero VITS noise, and decodes that clip three times. Peak RAM is the highest `dumpsys meminfo` `TOTAL` PSS sampled every 0.5 s during the run. Every run is a fresh process; values are the median of three runs.

Decoders, arm64-v8a, same clip (63232 samples, PCM SHA-256 `99277baa…57622` in all six runs, the same hash as on the emulator), same voice, same build. Runs alternated current and candidate engines.

| Engine | ZIP bytes | Peak RAM (3 runs) | Decode s, median per run | Decode s, median | Model load s | Transcript |
| --- | --- | --- | --- | --- | --- | --- |
| current (original decoder) | 60136101 | 346583 KB (346009, 346583, 350826) | 1.614, 1.838, 1.647 | 1.647 | 10.43 | identical to the input text in all 9 decodes |
| requantized candidate | 31153380 | 454980 KB (454980, 454965, 455322) | 3.228, 2.562, 2.766 | 2.766 | 9.57 | identical to the input text in all 9 decodes |

On this phone the requantized decoder uses about 108000 KB (106 MiB) more memory and decodes about 1.7 times slower than the current one; it only saves download size. Decode times also vary within a run. Candidate, decodes 1 to 3 per run: 2.297, 3.294, 3.228 s; 2.562, 2.991, 2.141 s; 2.425, 2.928, 2.766 s. The first decodes (median 2.425 s) are faster than the run medians (median 2.766 s). Current, same layout: 1.823, 1.614, 1.584 s; 1.838, 1.643, 2.005 s; 2.544, 1.647, 1.614 s. The cause of this spread was not investigated. Receipts: `task16-fp3-arm64-decoders-summary.txt`, per run `task16-fp3-arm64-{current,candidate}-{1,2,3}.json` and `-ram-N.txt`.

arm64-v8a vs armeabi-v7a, current engine. The v7a APK was installed with `adb install --abi armeabi-v7a` (`primaryCpuAbi=armeabi-v7a`, and the test reports `Process.is64Bit() == false`). This is a 32-bit process on a 64-bit phone (Fairphone 3), not a 32-bit phone.

| Measurement | arm64-v8a | armeabi-v7a (32-bit process) |
| --- | --- | --- |
| Cold start | not measured: the phone was locked for the whole session | not measured: the phone was locked for the whole session |
| `DeviceMeasurementTest` peak RAM, median of 3 | 346583 KB | 253761 KB (253761, 252388, 265319) |
| Decode s, median | 1.647 | 2.141 (per run 2.174, 2.141, 2.130) |
| Synthesis s, median | 3.42 | 6.71 |
| Model load s, median | 10.43 | 11.74 |
| `NativeSpeechTest` | OK (1 test), peak 326727 KB | OK (1 test), peak 246598 KB |

The v7a clip has the same length and transcript but a different PCM hash (`19e474fb…69b3cb`); 32-bit floating-point code paths do not give bit-identical synthesis. In the v7a `NativeSpeechTest` run (default VITS noise, so audio differs run to run) the French transcript repeated a fragment ("Bonjour, ceci est un message radio. Bonjour, ce"); the test passes because it checks for "bonjour". Receipts: `task16-fp3-v7a-summary.txt`, `task16-fp3-v7a-*`, `task16-fp3-arm64-native*`.

armeabi-v7a: measured as a 32-bit process on a 64-bit phone (Fairphone 3); the APK installs, speaks and transcribes there. It is still not distributed until measured on a 32-bit phone, because a phone with a 32-bit CPU (older cores, less RAM) is the case the 64-bit Fairphone cannot show.

#### Decisions and open items

- Whisper Tiny decoder: **owner decision: keep the original decoder**. The measurements favour it (lower peak RAM, faster decoding, identical transcripts on the Fairphone clip); the candidate only saves download size. Emulator (Task 9): 2 of 8 clips transcribe differently, decode time ratio 1.281, ZIP 60136101 → 31153380 bytes. Fairphone 3: identical transcript on the one English clip, decode 1.647 s → 2.766 s (ratio 1.68), peak RAM 346583 → 454980 KB.
- espeak-ng trimming: adopted. Trimmed and full data give bit-identical samples for all four sentences in fr and en-US, each variant in its own process ("Trimmed vs full espeak data, one process per variant" below; re-run with `android/scripts/compare_espeak_variants.py`). Every voice carries the union of the catalog languages' espeak files, and the app keeps one shared copy so removing a voice cannot break another language (Task 13).
- English voice A/B: no candidate left to compare. The lessac-low candidate cannot be offered: the licence of its training data allows research use only and forbids redistribution, so it is not in the catalog and not published. Its ZIP is 13885501 bytes vs 13979221 bytes for ljspeech (93720 bytes, 0.7% smaller).
- Resume after a dropped connection: observed (Task 11 section: `Range: bytes=1000000-` answered 206, pack verified and installed).
- Low space: refused before downloading (Task 11 section: `NotEnoughSpace`, nothing enqueued).
- Network boundary: the release dex references networking APIs only from `PackDownloads` (and its nested classes). `android/network-boundary-allowlist.txt` lists no library exceptions; `:app:checkNetworkBoundary` prints `NETWORK_BOUNDARY_OK` on HEAD (`task16-check.txt`), requires `PackDownloads` to be present, and was shown to fail on a planted `MainActivity` → `URL.openStream` call (`task12-bites.txt`).
- APK ceilings in `android/gradle.properties` stay at 12700000 (arm64-v8a) and 11700000 (armeabi-v7a) bytes: HEAD's release APKs (12270750 and 11313514 bytes) are larger than when the ceilings were set (12240298 and 11283062), so there was nothing to tighten. Headroom is now 429250 and 386486 bytes (3.4% and 3.3% of the ceilings).

#### Verification on HEAD

- `scripts/check.sh`: `CHECK_OK` (ruff, 162 Python tests, JVM tests, all APK builds, lint, size and network-boundary checks; `task16-check.txt`).
- Emulator, every class in `app/src/androidTest` in one run: `OK (30 tests)` (`task16-full-instrumentation.txt`). Packs pushed: catalog Tiny and Base engines, both catalog voices, plus the reference engine and full voices for `PackEquivalenceTest`; local pack server on port 8777 for the download tests. The two gated `PackDownloadTest` cases (connection drop, low space) skip by assumption in this run; they need a dropping server or a filled small AVD and were not repeated (results in the Task 11 section).
- The first full run had 4 failures (`NativeSpeechTest`, `PackEquivalenceTest#candidateDecoderTranscriptsAndTiming`, `PackManagerUiTest#englishStillSpeaksAfterTheFrenchVoiceIsRemoved`, `SpeechComparisonTest`), because the new `DeviceMeasurementTest` deleted its pack folder after it ran. The fix: it now clears that folder only before it runs and no longer deletes it afterwards. The re-run passed: `OK (30 tests)`.
- After the final review fixes: `scripts/check.sh` `CHECK_OK` (180 Python tests, JVM and release unit tests; release APKs 12277058 B arm64-v8a and 11319822 B armeabi-v7a; `NETWORK_BOUNDARY_OK` with the broader socket patterns and the `PackDownloads` positive control; `final-fix-check-c6.txt`). Emulator, every class in one run: `OK (36 tests)` (`final-fix-full-instrumentation.txt`): the in-process espeak test was removed (-1) and the new download (+2), sharing (+1) and pack-list (+3) tests added; four gated tests skip by assumption (connection drop, low space, candidate decoder, single espeak variant). `PackDownloadTest` alone `OK (7 tests)`, `SharingTest` alone `OK (6 tests)`.
- Import size cap: the largest catalog ZIP plus an eighth, 105334168 bytes (Whisper Base 93630372 + 11703796). Packs rebuilt the way sharing rebuilds them (ONNX entries at BEST_SPEED, other files at BEST_COMPRESSION), measured with the same `java.util.zip` code on the host: Tiny 60136101 → 65057882 B (+8.18 %), Base 93630372 → 101312922 B (+8.21 %), fr-siwis 6334594 → 6441011 B (+1.68 %), en-US-ljspeech 13979221 → 14340556 B (+2.58 %); `PackSharing.rebuild` on the emulator gave the same 6441011 B for fr-siwis. All BEST_COMPRESSION rebuilds were 112 to 224 B over the catalog size; storing ONNX entries uncompressed would add about 70 % and was not used.
- Limit of the combined run: within one process, espeak-ng keeps the data path of the first voice it initialised. In the 30-test run, `PackEquivalenceTest#trimmedEspeakSynthesizesIdenticalSamples` therefore most likely synthesizes with that first voice's espeak data, not with each trimmed or full voice's own copy, so it does not test the trimming there. The same applies inside that one test in the standalone Task 9 run (`private-receipt:task9-equivalence.txt`): the full French voice synthesizes first. The clean evidence is the separate-process comparison below; that in-process test has since been removed.

**Trimmed vs full espeak data, one process per variant.** `PackEquivalenceTest#singleVariantSynthesis` (gated by `-e variant fr-full|fr-trimmed|en-full|en-trimmed`; it skips in the normal suite) installs the Tiny engine and exactly one voice variant, passes that voice's own `tts/espeak-ng-data` to espeak-ng, synthesizes the two fixed sentences of its language with VITS `noiseScale = noiseScaleW = 0`, and writes the SHA-256 of the float samples, the sample count, the sample rate, a Whisper transcript, the data directory given to espeak-ng and the process id. Before each run the app was force-stopped and the shared copy `files/espeak-ng-data` and every other pack dir were deleted (`sharedCopyPresent` is false in all receipts). Emulator `Phonemesh_API_35`, five `am instrument` runs, five different process ids:

| Run | Variant | espeak-ng data given | Sentence 1 samples / SHA-256 | Sentence 2 samples / SHA-256 |
| --- | --- | --- | --- | --- |
| 1 | fr full | 355 files, 17991651 bytes | 33583 / `82523fc1…7bdd` | 44800 / `0562a017…b5a6` |
| 2 | fr trimmed | 8 files, 878224 bytes | 33583 / `82523fc1…7bdd` | 44800 / `0562a017…b5a6` |
| 3 | en-US full | 355 files, 17991651 bytes | 63232 / `99277baa…7622` | 64256 / `4680ddd6…2cf4` |
| 4 | en-US trimmed | 8 files, 878224 bytes | 63232 / `99277baa…7622` | 64256 / `4680ddd6…2cf4` |
| 5 | fr full (repeat) | 355 files, 17991651 bytes | 33583 / `82523fc1…7bdd` | 44800 / `0562a017…b5a6` |

Result: trimmed equals full, byte-identical, for French and for English; the repeat of fr full in a new process gives the same bytes. `android/scripts/compare_espeak_variants.py --serial emulator-5584 --receipts DIR` repeats the four runs (one `am instrument` process each, through `run_instrumentation.py`) and compares the hashes; on the final-fix build it printed `ESPEAK_VARIANTS_IDENTICAL` with the same sample counts and hashes as the table, pids 2214, 2260, 2304, 2346 (`private-receipt:final-fix-espeak-compare.txt`). Sample rates 16000 (fr) and 22050 (en-US). Receipts: `private-receipt:task16-espeak-{1..5}-*.json` and `.txt`, host comparison `task16-espeak-compare.txt`. With the new gated test the normal suite has 31 tests: `OK (31 tests)` with the three gated tests skipped (`task16-fix2-full-instrumentation.txt`).

## Task 9 gates: espeak trimming and decoder requantization

Emulator `Phonemesh_API_35` (arm64), `PackEquivalenceTest`, 2/2 pass.

**Trimmed espeak data (superseded).** This in-process result is not valid evidence: espeak-ng keeps the data of the first voice it initialises in a process, and the full French voice synthesized first, so the trimmed data was never used. The test was removed; the evidence is the one-process-per-variant comparison in the Verification on HEAD section. Original text: with VITS `noiseScale = 0` and `noiseScaleW = 0`, full-vs-full synthesis of each sentence is bit-identical (determinism guard), and trimmed-vs-full synthesis is bit-identical for all four sentences in fr and en-US. Trimmed means the core files plus `fr_dict`, `lang/roa/fr`, `en_dict`, `lang/gmw/en`; full means the untrimmed upstream `espeak-ng-data`. Voice pack sizes, trimmed vs full: fr-siwis 6334594 vs 14876735 bytes, en-US-ljspeech 13979221 vs 22521362 bytes.

**Requantized Whisper Tiny decoder: not adopted (owner decision: keep the original decoder).** Sizes: engine ZIP 60136101 bytes (original decoder) vs 31153380 bytes (requantized). 2 of 8 clips transcribe differently (both fr, same sentence), and the total decode-time ratio candidate/reference is 1.281 (adoption requires all identical and a ratio of at most 1.05). Differences are in `private-receipt:decoder-diff.md`. RAM was not measured.

| tag | variant | identical | reference s | candidate s |
| --- | --- | --- | --- | --- |
| en-US | normal | yes | 0.154 | 0.219 |
| en-US | quiet | yes | 0.144 | 0.211 |
| en-US | normal | yes | 0.151 | 0.197 |
| en-US | quiet | yes | 0.151 | 0.221 |
| fr | normal | yes | 0.119 | 0.162 |
| fr | quiet | yes | 0.116 | 0.160 |
| fr | normal | NO | 0.157 | 0.236 |
| fr | quiet | NO | 0.304 | 0.253 |

Totals: reference 1.296 s, candidate 1.659 s, ratio 1.281.

## Task 11 gates: in-app pack downloads

Emulator `Phonemesh_API_35` (arm64), minified debug build, host server `android/scripts/test_pack_server.py` serving `android/model-packs/`, reached from the emulator at `10.0.2.2`. The debug base URL (the default of debug builds; release builds and builds given `-Pphonemesh.packBaseUrl` use an HTTPS address, see `docs/android-design.md`) and the server default use port 8777, because another local service listens on `127.0.0.1:8765` on the development host (the emulator's `10.0.2.2` maps to host loopback, so it would answer instead). Run: `uv run --group packs python android/scripts/test_pack_server.py --dir android/model-packs --log private-receipt:server.jsonl`, then `python3 android/scripts/run_instrumentation.py --serial emulator-5584 --classes org.phonemesh.app.PackDownloadTest --expected 5 --receipt private-receipt:task11-download.txt`; the test still accepts instrumentation argument `port` to override.

**Normal run.** `PackDownloadTest`, `OK (5 tests)` (the drop and low-space tests skip by assumption). `voice-fr-siwis` (6334594 bytes) downloads through `DownloadManager`, matches the catalog size, installs through `PackStore`, and the ZIP is deleted; when two instances collect a finished download at the same time on two threads, exactly one result comes back (a success) and the ZIP is gone. A download the server answers with 404 is reported as "Problème de connexion. Réessayez." and leaves no ZIP and nothing pending. Server log: two full `GET`s, no `Range` (one earlier run also showed a `HEAD`).

**Dropped connection: resume observed.** Server started with `--drop-after 1000000`. `PackDownloadTest#resumesAfterTheConnectionDrops`, `OK (1 test)`. The server log shows the first `GET` (no `Range`) cut after 1000000 bytes, then a `GET` with `Range: bytes=1000000-` answered `206` (64, 66, 71 and 75 s later in four runs); the pack then verified and installed.

**Low space.** Small AVD `Phonemesh_API_35_small` (`system-images;android-35;default;arm64-v8a`). The emulator enforces a 6 GB minimum data partition for this image (`disk.dataPartition.size=2G` and `-partition-size 2048` were both raised to 6 GB), so the partition was filled with `fallocate` in `/data/local/tmp` to about 40950 KB available. `PackDownloadTest#lowSpaceIsRefusedBeforeDownloading` (`-e lowspace 1`), `OK (1 test)`: `start()` returned `NotEnoughSpace` and nothing was enqueued. `downloadsVerifiesAndInstalls` on the same device failed only at its first assertion with `NotEnoughSpace(neededBytes=69003782, freeBytes=41934848)`.

## Phase 3 sub-project 3a: UI core loop

Spec: `docs/specs/2026-10-06-ui-core-loop-design.md`. Emulator `Phonemesh_API_35` (arm64), minified debug build, fake radio and fake speech injected into `AppCore`; no microphone, playback or radio transmission in automated tests.

| Item | Before (Task 1 baseline) | After | Change |
| --- | --- | --- | --- |
| arm64-v8a release APK | 12277058 B | 12352398 B | +75340 B (budget about 150,000 B) |
| armeabi-v7a release APK | 11319822 B | 11395158 B | +75336 B |
| classes.dex (arm64 release) | 818484 B | 911348 B | +92864 B |
| resources.arsc | 40 B | 15068 B | +15028 B |
| name clips (res/raw) | none | name_fr.m4a 3831 B, name_en.m4a 3970 B | renamed by resource shrinking in the APK |

- Baseline dex and `resources.arsc` were measured from a clean release build of the baseline commit, whose APK sizes match the recorded baseline to the byte.
- `scripts/check.sh`: `CHECK_OK` on the final tree (`private-receipt:ui-final-check.txt`).
- Emulator, every class in `app/src/androidTest`: `OK (134 tests)` (`private-receipt:ui-final-full.txt`), with real packs pushed and the local pack server running. Skipped by assumption: connection drop, low space, candidate decoder, single espeak variant, name-clip export, screenshot tour (runs only in the screenshot build).
- Screen checks: every screen state passes the 48 dp, description, eight-word, technical-word and 18 sp checks (`ScreenChecksTest`). `A11yCheckTest` proves each check reports a deliberate violation. Normal builds set FLAG_SECURE on every screen; release always does (`ReleaseFlagsTest`).
- Screenshots: `docs/screenshots-phase3/` (nine states, captured from the test-only build without FLAG_SECURE).
- `speech-smoke` is outside the gate and did not compile before this work (`PackDownloads.kt`: unresolved `BuildConfig`); unchanged here.
- Owner walkthrough on the Pixel: pending.

## Sub-project 3a-2: visual guide

Spec: `docs/specs/2026-10-07-visual-guide-design.md`.

| Measure | Before | After | Change |
|---|---|---|---|
| arm64-v8a release APK | 12352398 B | 12542422 B | +190024 B (budget 250,000 B) |
| armeabi-v7a release APK | 11395158 B | 11585186 B | +190028 B |
| caption clips (res/raw) | none | 12 files, 84724 B | |
| how-to clips (res/raw) | none | 4 files, 28092 B | |

- `scripts/check.sh`: `CHECK_OK` on the final tree. Emulator `Phonemesh_API_35`, fake radio and fake speech: `OK` for all 247 selected tests in seven batches. Left out: the four real-speech classes and two voice-removal tests that load a real voice; the argument-gated tool tests skip by assumption.
- Screen checks: every state passes in light and in dark (`ScreenChecksTest`).
- Screenshots: `docs/screenshots-phase3/` (21 states in light and dark, and 27 `howto-*.png` stills, from the test-only build without FLAG_SECURE).

Fairphone 3, welcome screen, 25 s, one whole loop of 24 s and a little more (`dumpsys gfxinfo`): pending (the owner unlocks the phone first).

Fairphone 3, Help page (26 pictures, scrolled), 20 s: pending.

Owner check on the Pixel 8 Pro: pending.

### Voice step choices and welcome pacing

Emulator `Phonemesh_API_35`, fake radio and fake speech, 2026-10-10, on the tree with the numbered voice choices, the friend guide and the paced welcome story.

- `scripts/check.sh`: `CHECK_OK`. Release APKs: arm64-v8a 12586645 B, armeabi-v7a 11629405 B, +234247 B over the size before the visual guide (budget 250,000 B).
- Instrumented tests: 331 selected tests, all passed.
- `StoryTimelineTest` (JVM): every numbered step and the opening caption stay 4,000 ms in a loop of 24,000 ms, the action's pictures are unchanged, and a rest starts and ends on the picture the action stopped at.
- Screenshots: `docs/screenshots-phase3/` now holds 105 files; the two new states, in light and dark, are the voice step after a download that could not reach the internet and the friend guide.
- During setup the chats screen shows only the steps: the chat list, its empty hint and the plus button are absent until setup ends (`ChatsActivityTest`, `ScreenChecksTest`).
- Not checked on a screen by a person: the paced story in motion. The tests turn animations off, so the screenshots show its still frame.
- The sign for "no internet" is a voice download that failed without reaching the server or is waiting for the network; the app holds no permission to ask the phone about its connection.

### Pairing wait, the listen picture, large tips

Emulator `Phonemesh_API_35`, fake radio and fake speech, 2026-10-10.

- `scripts/check.sh`: `CHECK_OK`. Release APKs: arm64-v8a 12590393 B, armeabi-v7a 11633153 B, +237995 B over the size before the visual guide (budget 250,000 B).
- Instrumented tests: 343 selected tests, all passed. `docs/screenshots-phase3/` holds 107 files; the new state, in light and dark, is a chat with a tip and its large picture.
- Pairing: `PairingWaitTest` (JVM, 8 tests) covers one connection call for a radio that is not paired yet, the wait outliving the usual time limits, refused pairing and the 90 s limit; `AppCoreTest` and `RadioActivityTest` cover what the screens show, through the fake radio. Pairing with a real radio: pending — owner.
- The delivery tip shows only in a private chat (`TipsTest`, `ConversationActivityTest`).

### Stop by touch, returning tips, writing dots, radio and chat names

Emulator `Phonemesh_API_35`, fake radio and fake speech, 2026-10-11.

- `scripts/check.sh`: `CHECK_OK`. Release APKs: arm64-v8a 12593485 B, armeabi-v7a 11636245 B, +241087 B over the size before the visual guide (budget 250,000 B).
- Instrumented tests: 361 selected tests, all passed. `docs/screenshots-phase3/` holds 109 files; the new state, in light and dark, is the mic while words are being written (`07-writing*.png`).
- Stop: a locked recording stops with a real touch, and a touch the mic declined stays declined until it ends (`ConversationActivityTest`).
- Tips: a tip counts as learned only after its action or after it is closed; an unused tip comes back up to 3 times, the least shown first, one tip at a time (`TipsTest`, `SettingsTest`).
- Writing: while speech becomes text the mic shows three moving dots and "Writing your words…" (`ConversationActivityTest`).
- Names: the radio screen shows the name the radio announces; the shared chat is titled "Everyone nearby", or the radio's main channel name when its owner set one (preset names such as LongFast count as none) (`MeshtasticProtocolTest`, `RadioActivityTest`, `ChatsActivityTest`, `ConversationActivityTest`, `AppCoreTest`).
- Not checked on a phone: the dots in motion (the tests turn animations off), the Stop fix with a finger, and both names read from a real radio. Pending — owner.
- Later, 2026-10-12: the "slide left" tip shows only while a finger holds the microphone; locking by hand ends it as one showing, with no other tip in that recording (`TipsTest`, `ConversationActivityTest`). 363 selected tests, all passed; `07-recording-tip*.png` now shows a held recording.
- Later, 2026-10-12: the "slide up to lock" tip follows the same rule. A finger counts as holding only after `RecordGesture.TAP_MS` (300 ms), so a quick tap with a real finger never flashes a tip; a rotation lifts the hold and its tip leaves without counting a showing (`TipsTest`, `ConversationActivityTest`). 364 selected tests, all passed; `07-recording*.png` (a tapped recording) now shows no tip.

### Show the guide again, deleting a message

Emulator `Phonemesh_API_35`, fake radio and fake speech, 2026-10-12. The owner raised the growth allowance and both APK ceilings by 100 KB for this work (350,000 B; arm64 12,800,000 B; armeabi-v7a 11,800,000 B); it used about 1.7 KB.

- `scripts/check.sh`: `CHECK_OK`. Release APKs grew to +243163 B (arm64-v8a) and +243167 B (armeabi-v7a) over the size before the visual guide.
- Instrumented tests: 369 selected tests, all passed. No screenshot state changed: the new Settings button sits below the part `09-settings` shows; it was checked on the emulator with the capture-allowed debug build.
- Settings → "Show the guide again" / "Revoir le guide" brings back every tip and the hold-to-talk hint, then opens the welcome story. The radio, the voices and the finished setup stay (`AppCoreTest`, `SettingsActivityTest`).
- A long press on a message asks "Delete this message?" / "Supprimer ce message ?" with "Only on this phone. Others keep it."; Cancel keeps it. Deleting stops its playback, sends nothing, and a late delivery report finds nothing (`HistoryTest`, `AppCoreTest`, `ConversationActivityTest`). Each bubble is named for TalkBack (the sender in a group, then the words) and its long press is read as "Delete".
- Still to make: a how-to picture for the long press (deleting has no tip yet).

### Familiar chat features, wave 1 (no radio use)

Emulator `Phonemesh_API_35`, fake radio and fake speech, 2026-10-12. Spec: `docs/specs/2026-10-12-chat-features-design.md`.

- `scripts/check.sh`: `CHECK_OK`. Release APKs: +251915 B over the size before the visual guide (allowance 350,000 B); this wave added about 8.8 KB.
- Instrumented tests: 379 selected tests, all passed. JVM: `DaysTest` (4).
- Long press on a message opens one menu: Copy, Share, Forward (only when another chat exists), Delete (asks once more). Forward fills the other chat's draft and opens it; nothing is sent (`ConversationActivityTest`, `AppCoreTest`).
- Day dividers "Aujourd'hui" / "Hier" / the long date; one per day; a short bubble stays narrow (`DaysTest`, `ConversationActivityTest`). Screenshots `05-conversation*` and `05-conversation-mic-hint*` now show the divider.
- Long press on a chat: pin a private chat (it follows the group) or delete a chat after asking; the group only empties. The history moves to version 2 and a version-1 database keeps its chats (`HistoryTest`, `ChatsActivityTest`, `AppCoreTest`).
- Settings → "Lire les nouveaux messages à voix haute", off by default; a new message is read only while a screen is open, the microphone is free and nothing plays (`AppCoreTest`, `SettingsActivityTest`). Screenshots `09-settings*` show the switch.
- A first gate run caught every bubble stretched to full width (the row became vertical for the divider); fixed and covered by a test before this record.
- Still to make: how-to pictures for the message and chat long presses and for forwarding.

### Familiar chat features, wave 2: replies and reactions

Emulator `Phonemesh_API_35`, fake radio and fake speech, 2026-10-12. Spec: `docs/specs/2026-10-12-chat-features-design.md`.

- `scripts/check.sh`: `CHECK_OK`. Release APKs: +262175 B over the size before the visual guide (allowance 350,000 B); this wave added about 10.3 KB.
- Instrumented tests: 387 selected tests, all passed. JVM: `MeshtasticProtocolTest` (18), including Meshtastic's `reply_id` and `emoji` fields both ways, ids read as unsigned, and a reaction refused without the message it answers.
- Received messages keep their radio id; history version 3; a version-1 database still upgrades (`HistoryTest`).
- Reply: the bar above the draft, its cross, the send carrying the answered id, the quote in the bubble, and "Un message absent de ce téléphone" (`AppCoreTest`, `ConversationActivityTest`).
- Reactions: sent as the emoji alone with the reaction mark; one per person; never a bubble, unread or read aloud; dropped when over 32 bytes; nothing kept when the radio cannot take it (`AppCoreTest`, `HistoryTest`, `ConversationActivityTest`).
- A message that never went out offers neither Reply nor React.
- New screenshot state `05-conversation-reply` (light and dark): reactions under a message, a reply bubble with its quote, the reply bar above a draft. `docs/screenshots-phase3/` holds 111 files.
- Not checked with a real radio yet: replies and reactions between two phones, and how the official Meshtastic app shows ours.

### Familiar chat features, wave 3: planned messages

Emulator `Phonemesh_API_35`, fake radio and fake speech, 2026-10-12. Spec: `docs/specs/2026-10-12-chat-features-design.md`.

- `scripts/check.sh`: `CHECK_OK`. Release APKs: +269623 B over the size before the visual guide (allowance 350,000 B); this wave added about 7.4 KB.
- Instrumented tests: 394 selected tests, all passed. JVM: `PlanTimesTest` (4): the three choices, "this evening" only before 18:00, month end and the clock change, just after midnight.
- Permissions added and pinned by `AppBoundaryTest`: `USE_EXACT_ALARM`, `SCHEDULE_EXACT_ALARM` (Android 12 and older), `FOREGROUND_SERVICE`, `POST_NOTIFICATIONS` (never asked for). The service is a `shortService`, so `FOREGROUND_SERVICE_CONNECTED_DEVICE` is not used.
- Planning: "Plus tard" under a draft that fits, never while the region card asks; the draft and its reply become a planned message (history version 4); planned messages wait above the draft with "Envoi à …" / "Envoi demain à …" and a cross; the alarm follows the next one due (`AppCoreTest`, `HistoryTest`, `ConversationActivityTest`).
- Sending: a due message waits while the radio is away and goes out when it becomes ready, as a reply when one was planned, marked "Prévu pour …" (`AppCoreTest`, `ConversationActivityTest`). The alarm's receiver started the service, which sent the due message and stopped (`AppCoreTest`); on the emulator the service reached the foreground.
- New screenshot state `06-draft-planned` (light and dark). `05-conversation-reply*` and `06-draft-cut*` now show "Plus tard" under the draft. `docs/screenshots-phase3/` holds 113 files.
- A first gate run showed "Plus tard" pushing the region card's listening tip off the screen; it is now hidden while the region card asks, and `13-region-blocked-send` checks that.
- Not checked on a phone: an alarm waking the closed app (Android's background-start exemption for exact alarms), the notification, and the Fairphone (Android 10) path without a service type.

## Radio region: Togo legal notes and results

Spec: `docs/specs/2026-10-07-radio-region-design.md`.

### Legal notes (Togo)

These come from ARCEP Décision N°226/ARCEP/DG/22. They are outside what Phonemesh controls, so they are recorded here, not built:

- Short-range devices are licence-exempt but must be type-approved (Art. 5). Whether Heltec radios are approved in Togo is not known.
- Power amplifiers are forbidden (Art. 6).
- 500 mW is ERP, so it includes antenna gain. Meshtastic's 27 dBm `EU_868` limit is conducted power. A high-gain antenna at full power can exceed the limit. Phonemesh leaves `tx_power` alone. A later spec may cap it per country.
- There is no 915 MHz band in Togo.

The decision was read through OCR of a scanned PDF. The rows used here are clear and match CEPT ERC Rec 70-03.

### Country sources

Copied from `android/core/src/main/resources/countries.txt`, the only place a country is added:

```
DE | EU_868 | h:000000,dd0000,ffce00 | Bundesnetzagentur Vfg. 91/2025 (November 2025), Tabelle 2, Band Nr. 54: 869.4-869.65 MHz, 500 mW ERP, frequency access and interference mitigation techniques [7] or duty cycle <= 10 %
TG | EU_868 | h:006a4e,ffce00,006a4e,ffce00,006a4e; canton:d21034; star:ffffff | ARCEP Togo Décision N°226/ARCEP/DG/22 (30 Dec 2022), Annex 2: 869.4-869.65 MHz, 500 mW ERP, 10 % duty cycle
```

The `[regions]` and `[flags]` lines in that file are pictures only and support no country.

### Size

Release APKs from `:app:checkApkSize`, measured 2026-10-10. "Before" is the tree before any radio-region code.

| Measure | Before | After | Change | Ceiling |
|---|---|---|---|---|
| arm64-v8a release APK | 12542422 B | 12581837 B | +39415 B | 12700000 B |
| armeabi-v7a release APK | 11585186 B | 11624597 B | +39411 B | 11700000 B |

The growth is above the 30 KB per ABI at which the cause is to be looked up. The arm64-v8a size along the way: 12559513 B with the radio's region read and write (+17091 B), 12565233 B with the write, reconnect and verify flow and the send block (+5720 B), 12580065 B with the cards, the picture, the flag drawing, the two lists and their English and French strings (+14832 B), 12580113 B with the screen checks' shortened wait (+48 B), 12581837 B with the way back from a failure card, the block on Send again, the log lines and the all-or-nothing write (+1724 B). No dependency, permission or resource file other than `countries.txt` and strings was added.

### Emulator checks

Emulator `Phonemesh_API_35`, fake radio and fake speech, 2026-10-10. No real radio is involved in any of these.

- Region screen states (16, each in light and dark): Set up for Germany, Set up for Togo, the same question after setup, Change, no country known, country without rules, "My country is not here", working, ready, did not come back, did not take the setting, not changed, the blocked send on the chat screen, the country list, the helper list with nothing chosen, the helper list with a region chosen and the box ticked.
- `ScreenChecksTest` and `RegionScreensTest`: `OK (34 tests)`. For every region state in both themes `RegionScreensTest` runs the every-screen checks (48 dp targets, descriptions, 18 sp text, eight words, no technical words), the theme background and FLAG_SECURE, and checks that no word is cut or ends in dots, that no control is cut at the sides, and that the picture is whole, twice as wide as high and holding its still frame. The Germany and Togo pictures are checked for their flag colours.
- `ScreenshotTour`: `OK (1 test)`; `docs/screenshots-phase3/` now holds 101 files: 37 states in light and dark (21 earlier states, 16 region states) and 27 `howto-*.png` stills, from the test-only build without FLAG_SECURE. The tests turn animations off, so every region picture in the screenshots is its still frame.
- `RegionCardsTest`, `RegionActivityTest`, `RegionFlowTest` and `FlagPainterTest`: 57 tests, all passed.
- `RegionSetupTest` (JVM): 38 tests, 0 failures.
- "Did not come back" is reached in the screen states by shortening the 60 s wait through a test hook; the 60 s timer itself is covered by `RegionSetupTest` with a hand-run clock.

### Results

| Check | Result |
|---|---|
| Emulator checks | passed, see above (the complete suite and `scripts/check.sh` on the final tree: pending — owner) |
| Size before/after | arm64-v8a 12542422 B → 12581837 B; armeabi-v7a 11585186 B → 11624597 B; both under their ceilings |
| Pixel 8 Pro, new radio (region write on a Heltec, real restart timing) | pending — owner |
| Fairphone 3, new radio (region write on a Heltec, real restart timing) | pending — owner |
| Keep (faked US) | pending — owner |
| Helper (faked BJ) | pending — owner |
| Pairing code | pending — owner |
| Local `get_config` reply and passkey behaviour on real firmware | pending — owner |
| Country guess from a real SIM or network | pending — owner |
| Visual check of the cards and lists on the Pixel 8 Pro and the Fairphone 3 | pending — owner |

### Chat-gesture pictures, the "hold" tip, the time window and forward pictures

Emulator `Phonemesh_API_35`, fake radio and fake speech, 2026-10-12. Owner approved round 10 (`private-operator-record:visual-guide-mockups/phonemesh-howto-chat-r10.html`). Spec: `docs/specs/2026-10-12-chat-features-design.md`.

- Gate `chat4-gate3`: `GATE_OK`. 400 instrumented tests selected, all passed. After it, the time window's sun and moon got their own icons (`ic_plan_sun`, `ic_plan_moon`): the first version had overwritten Settings' Light/Dark icons. Gate `chat4-gate5` with that fix built and passed the size check (+302,671 B), but its device tests were cut short: the Mac had restarted, and the emulator came back with broken graphics ("Failed to find ColorBuffer"), so animated pictures never let the screen go idle. After a clean emulator restart, the classes in the failed batches passed on their own: `ThemeTest` (now counting 36 icons), `ChatsActivityTest`, `HowToViewTest` 14/14 and `ScreenChecksTest` 40/40. JVM: 207 core tests (new `PlanWindowTest` 8, `HowToScenesTest` and `TipsTest` extended) and 105 app unit tests. Release APKs: +302,671 B over the size before the visual guide (allowance 350,000 B); this work added about 33 KB.
- "Envoyer plus tard" replaces the three preset times: Aujourd'hui / Demain, "Choisir un jour" (Android's calendar, today to a year ahead), the time between − and + (15 minutes), the time opening Android's clock, sun or moon, a past time red with Planifier off, the speaker reading the choice. Opens one hour ahead, rounded up to a quarter (`ConversationActivityTest`: the window, a past time, the calendar).
- Dates in the window, the planned row and Android's clock and calendar follow the app's language, not the phone's. A first gate showed "Mon, Oct 12" and "Thursday 15 October" in a French app; `Ui.date` and `Ui.inAppLanguage` fixed it, and a test checks it.
- Dialog buttons ("Annuler", "OK") are now 18 sp and named for TalkBack (`Actions.readable`), which `A11yCheck` can now check in dialogs too.
- "Transférer à…" shows each chat's picture beside its name.
- The "hold a message" tip shows once after the "A message came" tip was closed; a long press also counts as learned.
- Help has a new group, "Autres gestes", with eight pictures: hold, reply, react, forward, delete, pin, later, later_pick. They draw the app's own icons and words. Four approved sentences were shortened to meet the eight-word rule (see the spec).
- New screenshot states (light and dark): `05-forward-to`, `05-hold-tip`, `06-plan-window`, `06-plan-window-day`, `06-plan-clock`, `06-plan-calendar`, `10-help-more`; plus eight `howto-*.png` stills. No existing screenshot changed. `docs/screenshots-phase3/` holds 135 files.
- Not checked on a phone: the real alarm sending a planned message while the app is closed, and the Fairphone (Android 10) look of the clock and calendar.

### Picture messages folded in, photo and camera fixes, and "waiting for a radio"

Emulator `Phonemesh_API_35`, fake radio, 2026-10-13/14. Picture work from `~/Desktop/phonemesh-pictures.patch` (sha256 `dd1f4adb…`), applied to `b13c3aa`. Spec: `docs/specs/2026-10-12-picture-messages-design.md`.

- Gate `pic-gate4`: the build, unit tests and size checks passed; device batches 1–8 passed; the emulator was then killed (exit -9, "Failed to find ColorBuffer"). After a cold boot, batches 9–11 passed on their own: `ScreenChecksTest` + `ScreenshotTour` 44/44 (`fin-9`), Settings/Sharing/StoryView/Theme 50/50 (`fin-10`). The run before that (`pic-gate3`) passed all 417 tests before the last layout fix. JVM: core 238, radio-ble 105, app 106.
- Size: release arm64 12,693,389 B, armeabi-v7a 11,736,149 B; growth 341,015 B. The owner raised the Gradle limits to 12,800,000 / 11,800,000 B and the growth allowance to 450,000 B (2026-10-14).
- **"Picture cannot be opened" on every photo (owner report):** `PictureMaker.load` took Android's measuring step, which returns no picture by design, as a failure. Fixed; `PictureMakerTest` reads a real JPEG and rejects a non-photo.
- **Taking a photo (owner report):** the screen only had the photo picker. Now "Prendre une photo" (camera app, writing into `CaptureProvider`'s one cache file, no permission, nothing in the gallery, deleted when the screen closes) and "Choisir une photo". Each failure has its own sentence.
- **WebP colour profile:** Android's encoder added about 500 B to every picture (a flat 31×21 picture was 548 B), so the 500 B Medium budget could never be met. `WebpContainer.minimal` drops it (`WebpContainerTest`); a scene photo at Medium is now 96×72 px, 492 B, about 8 s on air at LongFast.
- **Nothing that needs the radio is silent any more (owner decision):** with no radio ready, messages, pictures and reactions wait with a clock and "En attente d'une radio" (new status `QUEUED`), survive closing the app, and go by themselves in order once a radio is ready. FAILED now means the radio took a message and then reported it could not send it (tests updated to make failures that way).
- The six picture tests that had never run (`PictureCoreTest`) pass, plus one for a picture waiting for a radio.
- New screenshots (light and dark): `05-picture-choose`, `05-picture-ready`, `05-picture-bubbles`. On pictures, the status words go under the picture so they are never cut; the size and look buttons have no tick, so French words are not split.
- Not checked on phones yet: camera and gallery on the Pixel and Fairphone, real radio delivery times per size, the owner's reports.

## Picture viewer, upscaling and use in the chat

Tap a picture to open it large. It has seven views: exact pixels, smoothed, sharper (no AI), and four AI upscalers.
The AI views run on the phone's CPU through the ONNX Runtime that sherpa-onnx already ships, via a 7 KB JNI bridge
(`app/src/main/cpp/upscale_jni.c`). The models are not in the APK; they are listed in `docs/dependencies.md` and copied
onto test phones into `files/upscalers/` (the app's private storage; on Android 11 and later the app cannot read files
`adb push` puts in its shared folder). Large models work in tiles; a progress bar shows the tiles, or moves without end
while a model loads.

The view on screen can be saved to Photos (JPEG in Pictures/Phonemesh, dated now) and shared. Saving does not change the
chat. "Utiliser dans la discussion" makes that view the chat's picture on this phone only: the app keeps a JPEG at the
bubble's width (60% of the screen) and remakes the full size when the picture is opened. "Revenir à l'original" undoes
it. Deleting the message deletes the kept view. A long press on a picture gives Open, Save, Share, Forward (private chats
only; the same bytes go again, after Send), Reply and React (once the other radio has confirmed the picture, which both
phones then name by its first piece's radio id), and Delete.

Results (2026-10-14):
- ONNX export parity with PyTorch: max abs diff 3.0e-6. Mac CPU timing: small models 12-128 ms, large 0.3-3.1 s.
- On the emulator, `PictureLooksTest` (the bridge with a tiny model, whole and tiled paths, the views without a model),
  `PictureCoreTest` (radio ids for replies, forwarding) and the viewer test in `ConversationActivityTest` (menu, forward,
  views, progress bar, save, use in chat, back to the original, cleanup) all pass.
- Full suite: 429 tests. Batch 10 hit the harness timeout under host load after 33 passing tests; the remaining 11 passed
  as `Class#method` (receipt `use-rest`).
- Phone speeds of the AI views are not yet measured; the viewer shows the time each view took.

### Upscaling: cancelling a view (2026-10-14)

A Pixel test with screen recording showed every AI view stuck at 0 %. The log showed no error: the picture screen was
opened five times in 80 s, and each AI request waited behind the first large-model job, which kept running after the
screen closed. Fix: a newer choice, or leaving the screen, cancels the running view at its next piece; "Arrêt de
l'affichage précédent…" shows meanwhile; the time shown counts only the work; each view's time goes to the app log
(tag `PhonemeshPicture`). `PictureLooksTest` (5 with the new cancellation test) and the viewer test in
`ConversationActivityTest` pass (receipt `cancel-a`). No other test or screenshot state reaches the viewer.

### Upscaling speed (2026-10-14)

- Pieces for the large models follow the phone's memory: 7 GB or more → 256 px (a Maximum picture in one go), 3 GB or
  more → 96 px, otherwise 48 px. On the Mac CPU, a Maximum picture through Real-ESRGAN x4plus took 6.8 s in 48 px
  pieces, 4.0 s in 96 px pieces and 3.2 s whole. Peak memory: about 320 MB at 96 px, about 700 MB whole.
- AI views already made are kept in the app's cache (JPEG 95, at most 50 MB, oldest first) and open at once; deleting
  the picture deletes them.
- Engine trial: the first run of a model compares ONNX Runtime's CPU kernels with XNNPACK and remembers the faster.
  sherpa-onnx's runtime is built without XNNPACK ("not supported in this build"), so the CPU engine is kept; the
  trial costs one failed open per model, once.
- `PictureLooksTest` (8) and the viewer test pass (receipt `speed-a`).

### Upscaling on ncnn: graphics chip and processor (2026-10-14)

- ncnn 20260526 (Vulkan build) is in the app with the bridge `upscale_gpu.cpp`. The models' ncnn copies (pnnx 20260704,
  fp16 weights) sit beside the ONNX files on test phones. Release APK growth for ncnn: +3,668,435 B (arm64), about
  +2.8 MB (armeabi-v7a). The owner approved it; `BUDGET` became 4,120,000 and the ceilings 16,470,000 / 14,610,000.
- `PictureGpuModelsCheck` (by hand, with the real models copied onto the emulator; receipt `gpu-models7`):
  - ncnn on the processor in 32-bit matches ONNX Runtime (largest difference 0.003-0.015 on a noise pattern); the
    conversion is right.
  - 16-bit arithmetic on the processor differs by up to 0.28, too much.
  - The emulator's software Vulkan (llvmpipe) gives wrong pictures in both modes. That says nothing about phones, but
    it showed the trial's safety net working: the trial rejected both modes and kept ncnn on the processor.
- On the emulator, ncnn on the processor was 5.3× faster than ONNX Runtime for the small model (37 vs 197 ms per
  64 px trial piece) and 2.7× faster for the large one (1.3 vs 3.6 s).
- The first run of a model on a phone tries ONNX Runtime, ncnn on the processor, and ncnn on the graphics chip in 16-
  and 32-bit. It keeps the fastest whose picture matches ONNX Runtime's (mean difference ≤ 0.004, largest ≤ 0.05), and
  logs each result under `PhonemeshPicture`. The trial is not counted in the time shown.
- `PictureLooksTest`, `PictureGpuModelsCheck` (no models: nothing to compare) and the viewer test pass (receipt `gpu-b`).
- **First-use trial (2026-10-14):** the trial now runs on a 48 px piece. A way whose warm-up picture is already wrong
  is not timed. Without an ncnn copy there is no trial. While it runs, the viewer shows "Setting up for this phone
  (once): N %" with a bar, one step per engine. `PictureLooksTest` covers the steps (0, 25, 50, 75, 100), no second
  trial, and no trial without an ncnn copy, using a tiny ncnn test model in `androidTest/assets` (receipt `prep-a`;
  10 tests with the viewer test).
- **Crash on the second picture (Pixel 8 Pro, 2026-10-14):** SIGABRT in `libncnn.so` (`__kmp_debug_assert` →
  `__kmp_fatal` → `abort`, ncnn's OpenMP runtime), each time on a fresh `Thread-N`: the viewer started a new thread
  per request. Fix: every AI view (and `release`) now runs on one long-lived worker, `PictureLooks.worker`, and
  `KMP_AFFINITY=disabled` is set before ncnn loads. Test `ncnnViewsWorkFromSeveralThreadsAndFromTheWorker`.
- **Setup once per model family:** the quick and gentle models share one design, as do the two large ones. After the
  first full trial in a family, its sibling only checks that the kept engine gives its picture too (one run per
  engine), then uses it. Test `theSecondModelOfAFamilyOnlyChecksTheChosenEngine`; receipt `omp-b`, 12 tests.
- **A bar that moves over time (2026-10-14):** with ncnn a whole photo is one or two pieces, so a bar fed only by
  pieces jumped 0 → 100 %. Each model's speed on this phone (ms per source pixel) is now kept: first from its engine
  trial, then from every view. The bar rises over the expected time up to 95 %; finished pieces can move it ahead,
  never back. With no time known yet it rises like 90·(1−e^(−t/4 s)). Tests `theNextViewOfAModelKnowsAboutHowLongItTakes`,
  `theEngineTrialGivesAFirstGuessAtTheSpeed`; receipt `bar-b`, 14 tests.
- Updating the app keeps its engine choices, so a model set up under an earlier build skips the setup.
- **Fairphone 3 (Adreno 506, Vulkan 1.1, driver 2020-05-28), first-use trial (log `fp3-trial-log.txt`):** the
  graphics chip's pictures are right (mean difference 2.5e-4 in 32-bit) but it is slower than ncnn on the
  processor: AI quick 586 ms vs 95 ms, AI large 9.0 s vs 2.9 s per trial piece (ONNX Runtime 206 ms / 3.3 s). ncnn on
  the processor is kept for both families, which is correct. The driver has no 16-bit storage or arithmetic, so its
  "16-bit" run equalled the 32-bit one (596 vs 586 ms) and only lengthened the large setup (about 56 s). The trial now
  skips 16-bit on such chips (`NativeGpu.fp16()`).

### Accounts port broadcasts, probe T1, and reconnecting on Android 10 (2026-10-14)

- `radio-ble`: port 301 (`ACCOUNT_PORT`) broadcasts. `buildBroadcastDataToRadio` sends with no want_ack and only
  on 301. The transport passes 301 broadcasts from other radios to `Listener.onBroadcastData`, with
  "rssi/snr/hops". JVM tests in `PrivateDataProtocolTest`.
- Probe build `-Pphonemesh.t1probe=true` (debug only; `BuildConfig.T1_PROBE` is false otherwise):
  - `T1ProbeRun` is started by adb broadcast and logs to `files/t1-probe.log`.
  - Its payload is `core/T1Probe`, with every byte checked on arrival.
  - Results are in `private-operator-record:accounts-t1.md` and the spec.
- **Reconnecting (Fairphone 3, Android 10):** the app asked for the 512 MTU 1-2 ms after the link came up, and
  Android 10 dropped the request ("configureMTU() - No connection"). The app then gave up after 10 s. Connects that
  failed with status 133 were not retried, so one session needed four tries. Fix:
  - The first request now waits 500 ms after the link comes up.
  - The MTU request times out after 4 s.
  - A setup that fails before the radio is ready is tried twice more, 1 s and 3 s later (`SetupRetry`), but never
    after the radio was ready or while pairing.
  - JVM tests: `SetupRetryTest`, `SafeGattQueueTest`; 687 JVM tests pass.
  - Emulator: `AppBoundaryTest` and `AppCoreTest`, 44 OK (receipt `ble-retry`). Those are the only androidTest
    classes that reach `BleMeshTransport` (grep).

### Accounts crypto, step 2: primitives (2026-10-14)

- `core/.../crypto/`:
  - `P256`: compressed points, with every outside point checked (on the curve, x < p, no identity); ECDH; ECDSA
    with raw r‖s and strict DER at the JCA boundary.
  - `Hkdf`: RFC 5869, SHA-256.
  - `Aead`: AES-256-GCM, the nonce never sent, with a test hook that sees every key and nonce pair.
  - `Bytes`: constant-time equality and fixed-width integers.
  - Platform crypto only, no new library.
- Tests (JVM, 15; core 261 pass):
  - NIST CAVP P-256 ECDH (25), public-key validation (12) and SigVer with SHA-256 (15), from the official zips.
  - RFC 5869 A.1-A.3, parsed from the RFC text.
  - 160 cases cross-checked against pyca/cryptography 44.0.2: `private-operator-record:crypto-vectors/crosscheck.py`, seed
    20261014, output in `core/src/test/resources/crypto/crosscheck-primitives.txt`. ECDSA is checked by
    verification, since its nonces are random.
  - Bad points, out-of-range and non-strict signatures, and every tampered GCM byte are refused.
- Still to confirm on Android (step 9): the same JCA names (`AlgorithmParameters EC`, `ECDH`, `SHA256withECDSA`,
  `AES/GCM/NoPadding`) on Android 10 and 15, and Keystore keys with `KeyAgreement` on Android 12+.

### Accounts crypto, steps 3-6: cards, starts, ratchet, wire v2 (2026-10-14)

- `core/.../account/`:
  - `ContactCard`: v1, the prekey signed by the identity key; strict decoding.
  - `AccountId`: SHA-256(IK)[0..8], ordered unsigned.
  - `InviteLink`: base64url after `#`, no padding.
  - `SafetyPicture`: 4 of 16 icons.
- `core/.../session/`:
  - `OwnKeys` and `SoftKeys`.
  - `Start`: the QR start and the link start with its hello and hello codes.
  - `Ratchet` and `SessionState`, versioned bytes.
- `core/.../wire/`: `WireV2` header, `Body` kinds 1-7, `HubAck` (port 302), `SharedChatWire` (port 303). Packets
  are at most 228 bytes.
- Tests: core 290 pass. The new classes are `AccountTest` 7, `StartTest` 6, `RatchetTest` 8, `TranscriptTest` 1
  and `WireTest` 7. They cover:
  - both QR sides agree and either may write first; the L/H split; a hello opens only for its owner on its day
    (±1);
  - forward secrecy (a stored state cannot reopen a delivered packet, and no used key is kept); healing (a state
    copied mid-conversation cannot read after two turns); replay refused; state round-trips;
  - the delayed step, and a held keyless packet;
  - no key and nonce pair is ever used twice (1,200+ seals watched);
  - 10,000 seeded random-delivery runs (order, loss, duplicates): nothing is delivered twice or altered, and
    without loss everything arrives;
  - the size limits (text 199/164, picture part 198, receipt 30, shared chat 228);
  - 100,000 random inputs into every decoder: no exception.
- **Independent cross-implementation:** `private-operator-record:crypto-vectors/transcript.py` (pyca/cryptography 44.0.2)
  implements the same rules and writes `core/src/test/resources/crypto/transcript.txt`. It holds 15 packets: QR and
  link starts, steps, out-of-order delivery across a step, a delayed step and a replay. Kotlin reproduces every
  packet byte for byte.

## Accounts crypto review fixes (step 7)

- Review: `private-operator-record:accounts-crypto-review.md` (independent sub-agent, report only, PoCs in its scratch dir).
- Fixes listed in the accounts spec, "Changes after the crypto review".
- `./gradlew :core:test`: 304 tests, 0 failed (`private-receipt:crypto-review-fixes3.log`). Includes
  `TranscriptTest` (the Python implementation `private-operator-record:crypto-vectors/transcript.py`, rewritten for the new rules: 31
  sends, receipts and the hello byte for byte), the 10,000-run random delivery test, the key-and-nonce reuse watch
  over QR and link sessions, and one attack test per fixed finding.
- `:radio-ble:test :app:testDebugUnitTest :app:compileDebugKotlin :app:compileDebugAndroidTestKotlin`: OK.

## Hub prototype, step 15 (JVM)

- `mesh-protocol` split out of `radio-ble`; `radio-ble` 224 and app 217 JVM tests pass, androidTest compiles. The debug
  APK's classes match the previous demo build's for `org.meshtastic.*` (906) and `org.phonemesh.ble.*` (113); the only
  change is `MeshtasticProtocolKt` becoming `BleUuidsKt` (`private-receipt:hub-step15b.log`).
- `hub` 23 tests (`private-receipt:hub-step15.log`): framing with any split and log text between frames, airtime
  against the Semtech formula (436, 682, 1911, 2116 ms for 1, 36, 202, 228 bytes on LongFast), mailbox by code,
  hellos and shared posts, duplicates, malformed packets, restart, a crash-cut record, expiry, long poll; turns between
  phones, the duty cycle over an hour, the queue cap, acknowledgement batching, the rebroadcast-mode warning; the
  serial radio against a fake radio; HTTPS with a pinned key (a wrong key is refused) and a real sealed message from
  one phone's session through the hub to the other's.
- Not yet checked: the radio on the Mac's USB port (needs the owner's radio).

## Accounts step 9: keys and storage on the phone

- `AccountStore` (app): the identity key in the Android Keystore (P-256, sign and agree) on Android 12+, otherwise a
  software key sealed by `Vault` (a Keystore AES-256-GCM key; every sealed value bound to its row's label). Signed
  prekeys are sealed software keys, rotated every 30 days, the previous one kept 30 more. Sessions are stored sealed,
  with their serial outside the sealed bytes; an older or equal serial is refused (review F6), and a packet is stored
  in the same transaction as the state that sealed it (F3).
- History v6: `account`, `prekeys`, `contacts`, `sessions`, `outbox`, `hellos_seen`; chat kind `PERSON`. Skipped
  message keys stay inside each sealed session state and recipient codes are derived from it, so the plan's
  `skipped_keys` and `codes` tables are not needed. Old radio chats become read-only with the step 12 screens.
- Emulator (API 35), `private-receipt:step9-a.txt`: `AccountStoreTest` 8, `HistoryTest` 13, `AppBoundaryTest` 3, OK (24).
  Covers the Keystore and the forced Android 10/11 path each running a real QR start and messages both ways with the
  core, keys and agreements surviving a restart, prekey rotation (a hello to the old card opens for 30 days, not 60),
  sessions refusing an older state and a sealed state moved to another row, hello replays, no key in logcat, and a
  version-5 history keeping chats, messages and pictures. `AppCoreTest` 41 rerun: `private-receipt:step9-b.txt`.
- `grep -ln History app/src/androidTest` lists only `AccountStoreTest` and `HistoryTest`, both run.
- Still to check on the owner phones: the Keystore path on the Pixel (Android 15, hardware) and the sealed path and
  JCA names on the Fairphone (Android 10).
