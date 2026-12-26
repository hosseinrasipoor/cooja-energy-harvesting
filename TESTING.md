# Verified development baseline

The following checks passed locally on 2026-12-26. They establish software
integration, not physical calibration or equivalence with a research paper.

| Component | Tested version |
|---|---|
| Contiki-NG | `b6492b297e14e47917571023c278bf1c2e39e133` |
| Cooja | `fabff3ee41eeeb6f3de7bd11f7c9cdf0a7d7dfc4` |
| Java | OpenJDK 25.0.5.1 |
| Gradle | 9.6.1 wrapper |
| MSP430 compiler | msp430-gcc 4.7.2 |
| Runtime | Ubuntu under WSL2, headless Java |
| Motes | Two emulated Z1 motes; mote 1 externally powered |

`./gradlew --offline -PcoojaJar=/path/to/cooja.jar check jar` passed. The executable
model suite made 2,032 assertions, including repeated interval/invariant checks.
It covers solar input totals and interval partitioning, CSV interpolation and
invalid input, battery bounds, conservation, hysteresis, overflow and unserved load.

## Actual Cooja integration

Each case ran for 30 simulation seconds with 62 telemetry rows including time zero.
All exported balance errors were below `1e-8 J` in absolute value.

| `--case` | Verified behavior |
|---|---|
| `constant-gating` | Battery depletion and recovery reached the firmware; both gate-off and gate-on messages appeared |
| `msp430-solar` | CPU/radio state consumption was positive; integrated synthetic input reached exactly 75 J within tolerance |
| `firmware-owned` | Plugin left the firmware's initialized 15,000 mJ battery and power gate unchanged |

The tested plugin jar SHA-256 was
`12d8fb075a622fc4b162e3f5ac8e66a800fab813be05de48cdcd697830788407`.
Build archives can differ after rebuilding; each smoke run records its actual jar
and firmware hashes in `result.json`.

The time-zero bridge sample may precede firmware data initialization. Attachment
assertions therefore inspect samples from time 2 s onward. The firmware bridge
gates radio/data activity; it does not remove CPU power or implement a cold reboot.

Manual GUI behavior, other Cooja revisions, dynamic mote changes, long runs and
large topologies have not been independently validated by these three tests.
Reproduce the commands in README before claiming support for another environment.
