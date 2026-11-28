# hush-hush-hush

Structure only. No backend code, build file or deployment config exists yet.

Planned layout (proposal agreed in chat; frameworks not settled):

- backend/ : Java backend (build tool and framework to be chosen)
  - src/main/java/com/hushhush/api : HTTP requests, responses, errors
  - src/main/java/com/hushhush/intake : read spreadsheets, flag bad or missing data
  - src/main/java/com/hushhush/model : cases, events, findings, evidence references
  - src/main/java/com/hushhush/engine : workflow reconstruction, timing, deviations (no AI)
  - src/main/java/com/hushhush/explain : explanations; NVIDIA kept separate from calculations
  - src/test : tests mirror the parts above
- docs/api-contract.md : request and response shapes for the frontend (not written yet)

Planned but not created: pom.xml (or Gradle file), Dockerfile, Application class, application.properties.
Empty folders hold a .gitkeep file so Git tracks them. The package name com.hushhush is a placeholder.
