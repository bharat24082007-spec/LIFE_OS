# LifeOS development conventions

## Feature freeze

After tagging `v2.1-feature-freeze`, pause feature development pending completion of the manual checklist. Record device, OS, result and reproducible defects in the project’s verification documents.

## GitHub delivery

- Publish every verified development milestone to [bharat24082007-spec/LIFE_OS](https://github.com/bharat24082007-spec/LIFE_OS). Use GitHub CLI authentication for the repository owner account. Preserve the active account for other repositories.
- Push V2 changes to the `v2` branch while it is under development. Keep the MVP checkpoint available on `main` and at its tag. Use normal fast-forward updates and never force-push.
- Review the staged diff for credentials, personal data, local configuration and generated artifacts before pushing to this public repository. Keep signing keys, database files, personal attachments and build outputs out of source control.
- Confirm the remote branch points to the commit you intended to publish. Record build and test results alongside the milestone.

- Build native Android with Kotlin, Compose Material 3, Navigation Compose, Hilt, Room, coroutines and StateFlow. Keep UI, data and platform integrations in separate packages.
- Keep composables responsible for rendering and interaction. Put mutations in view models and repositories, and keep parsing and decision logic independently testable.
- Store personal content in app-private storage. Use the Android Sharesheet and system pickers for imports. Treat source content as data, preserve its provenance and require confirmation before acting on inferred information.
- Export Room schemas and supply explicit paths between released schemas. Preserve source links during task conversion and define what happens on deletion. Keep multi-record mutations transactional.
- Introduce permissions only when their feature ships. Do not log content or credentials. Prefer bounded local work with explicit failure states.
- Run the Gradle wrapper, JVM tests and Android tests on an available device after each phase. Record actual outcomes and limitations in ROADMAP.md.
