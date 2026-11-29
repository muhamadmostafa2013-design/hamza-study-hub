---
name: android-release
description: Use for building APKs, debugging Android CI, reviewing failures and checking Family Hub release readiness.
---

# Android release validation

1. Check the branch and exact commit; inspect the current CI workflow and latest run. Read only files relevant to the first failing step.
2. Record expected behavior, actual behavior, first failure, run ID, job ID and minimal sanitized error. Classify environment, compilation, test, lint, artifact or physical-device failure.
3. Reproduce using the same revision and configuration where feasible. Do not replay writes to real accounts or production APIs. If missing evidence, mark the replay blocked; do not synthesize a successful result.
4. Implement a scoped fix on the isolated branch. Keep previous regression checks; add a reproducible negative/positive case when a product bug is found. Environment fixes must not reduce application target or skip tests without explicit review.
5. Independent CI must run unit tests, lint and assembleDebug. Evidence includes exact commit, run URL, results, APK artifact and SHA-256. A failed or missing gate means NOT VERIFIED, not success. Repeated identical failures should trigger root-cause review rather than unbounded retries.
6. Physical device checklist (synthetic data): install debug APK without replacing production; test multi-child isolation, tasks, source imports, grades, fees, attendance, restart persistence, image review, encrypted backup and restore, Arabic RTL/German LTR, interruption and accessibility. Capture results by device/OS/build; no student names or messages in screenshots.
7. Separate gates: Android build, physical device, authentication, multi-device sync, school consent, privacy/security, billing sandbox and pilot acceptance. No commercial approval until all relevant gates pass and a human reviewer approves.
8. Update MEMORY.md with the checkpoint and evidence. Keep failure logs outside prompts where possible; link to them, and summarize only the first actionable failure.

## Evaluation distinction

A code agent may propose a fix and tests. An independent CI job or reviewer checks the outcome; private benchmark fixtures should not be supplied to the implementation agent. Track regression reliability, build time, attempts, and actual costs if measured. No invented metrics, no production replays, no autonomous publishing.
