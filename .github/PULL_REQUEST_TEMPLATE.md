## Summary
Describe what this pull request fixes or improves on the supported OverBolt OS hardware stack.

## Checklist
- [ ] Changes stay scoped to the supported hardware stack (or improve forkability without adding multi-brand bloat).
- [ ] `./gradlew :app:testDebugUnitTest` and `./gradlew :app:assembleDebug` pass cleanly.
- [ ] Zero secrets, `.env` files, `firmware/secrets.h`, `*.jks` keystores, tokens, or personal emails are committed.
- [ ] No prohibited Android permissions (`READ_EXTERNAL_STORAGE`, `READ_MEDIA_*`, `SYSTEM_ALERT_WINDOW`, `BIND_ACCESSIBILITY_SERVICE`, `REQUEST_INSTALL_PACKAGES`) were added.
- [ ] Interactive Compose controls include `Modifier.testTag(...)`, `contentDescription`, and >= `48.dp` touch targets.
- [ ] I agree that this contribution is licensed under the Apache License, Version 2.0.
