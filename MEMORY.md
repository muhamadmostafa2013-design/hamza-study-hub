# SmartEdu Family Hub — engineering checkpoints

This is project state, not user memory. Keep only technical facts and evidence links; never include personal data or credentials. Append a dated checkpoint after material work; compact older entries when exceeding 200 lines or 25 KiB.

## 2026-11-29 — Beta 01.1 baseline
- Branch: feature/family-hub-beta01; PR #14 (draft, not merged): https://github.com/muhamadmostafa2013-design/hamza-study-hub/pull/14
- Successful CI for head bf3c1657130533d0a0639edd984331eba9fc4722: https://github.com/muhamadmostafa2013-design/hamza-study-hub/actions/runs/46266989416
- CI verified unit-test task, lint, assembleDebug, APK presence and SHA-256 file creation; Gradle reported BUILD SUCCESSFUL in 4m 24s. The archive is 53,676,954 bytes.
- Debug archive: https://github.com/muhamadmostafa2013-design/hamza-study-hub/actions/runs/46266989416/artifacts/15312379332
- Test reports: https://github.com/muhamadmostafa2013-design/hamza-study-hub/actions/runs/46266989416/artifacts/15312697444
- First failure: run 46264281696, SDK package name android-37 unavailable; corrected installation to actual android-37.0. Second: run 46264395117, Robolectric initialization errors; pinned both family test classes to API 35, app target remains API 37.
- Next gate: install debug APK on a real Android phone with synthetic data; exercise two children, tasks, records, OCR, backup/restore and RTL/LTR. No physical device result yet.
- Unresolved: cloud backend deployment and Android authentication/sync wiring, authorized real school accounts, French UI/translation, subscription sandbox, security review and parent pilot. Do not release or merge to main based on CI alone.
