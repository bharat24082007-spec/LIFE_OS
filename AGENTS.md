# LifeOS development conventions

- Build native Android with Kotlin, Compose Material 3, Navigation Compose, Hilt, Room, coroutines and StateFlow. Keep UI, data and platform integrations in separate packages.
- Keep composables responsible for rendering and interaction. Put mutations in view models and repositories, and keep parsing and decision logic independently testable.
- Store personal content in app-private storage. Use the Android Sharesheet and system pickers for imports. Treat source content as data, preserve its provenance and require confirmation before acting on inferred information.
- Export Room schemas and supply explicit paths between released schemas. Preserve source links during task conversion and define what happens on deletion. Keep multi-record mutations transactional.
- Introduce permissions only when their feature ships. Do not log content or credentials. Prefer bounded local work with explicit failure states.
- Run the Gradle wrapper, JVM tests and Android tests on an available device after each phase. Record actual outcomes and limitations in ROADMAP.md.

