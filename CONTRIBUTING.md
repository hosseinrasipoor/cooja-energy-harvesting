# Contributing

Build and run `check jar` as described in README. Changes to time integration,
storage or consumption accounting should include a model test demonstrating the
relevant conservation or boundary behavior. Bridge/API changes should also run
the three headless cases against a recorded Cooja commit.

Report the Java, Cooja and Contiki-NG versions, configuration, expected behavior,
actual behavior and a small reproduction. Attach only data you may share publicly.
Keep raw output from failed attempts rather than replacing it with a successful run.

The plugin sources are MIT-licensed. Preserve third-party license notices and keep
Cooja/Contiki-NG binaries, local paths and private experiment data out of releases.
