# Cooja Energy Harvesting

An external energy-input and battery plugin for modern Cooja. It adds constant,
synthetic solar, and CSV input profiles, bounded storage, depletion/recovery
hysteresis, per-mote configuration, CSV telemetry, and an optional firmware bridge.
No Cooja core patch is required. This is a new implementation, not a drop-in port
of the old SensEH GUI.

**Status:** development version 0.1.0. Compiles against Cooja commit
`fabff3ee41eeeb6f3de7bd11f7c9cdf0a7d7dfc4` with Java 25. Energy-model tests pass.
Three real, headless Cooja integration cases pass on two emulated Z1 motes:
depletion/recovery, state-measured consumption with synthetic solar input, and
firmware-owned battery isolation. See [TESTING.md](TESTING.md). The GUI has not
been manually tested. No GitHub release has been published; compatibility with
other Cooja commits is not yet established.

## What it does

- Integrates a selected input profile in joules, using simulation time.
- Stores input in a configurable finite energy reservoir and records overflow.
- Separates requested load, delivered energy and unserved load; checks energy balance.
- Uses different depletion and restart thresholds.
- Measures MSP430 CPU/radio state durations, or uses a configured synthetic constant load.
- Supports GUI and headless simulation, dynamic mote addition/removal and per-node overrides.
- Optionally publishes battery energy and power permission to cooperating firmware.
- Writes telemetry to a **new** CSV file; it refuses to overwrite an existing run.

The pure energy models are independent of Cooja and are tested separately.

## Two modes: monitoring and firmware gating

For an arbitrary firmware image, the plugin models and displays energy only. It
does **not** magically stop an emulated CPU when a simulated battery is empty.
Such rows are labeled `monitor-only` in the UI/CSV.

Cooperating firmware exports these fixed-width volatile symbols:

```c
volatile uint8_t eh_plugin_mode = 1;
volatile uint32_t eh_plugin_battery_mj = 15000;
volatile uint8_t eh_plugin_power_ok = 1;
```

In this mode, the plugin writes the battery energy and power permission. Firmware
must actually stop application sends and turn the MAC/radio off when permission
is zero, then restore it on recovery. `examples/firmware/eh-demo.c` implements that
contract. It gates radio/data activity; it does not emulate removal of all CPU
power or a cold reboot. An image without a plugin keeps its initialized values.

Setting `eh_plugin_mode` to zero makes firmware the owner of its battery model;
the plugin then labels it `firmware-owned` and does not write those symbols. Do
not run firmware and plugin harvesting as two simultaneous owners of one battery.

## Build

Install/build Contiki-NG and Cooja separately, using the Java version required by
that Cooja revision (Java 25 for the tested development checkout). From this folder:

```sh
./gradlew -PcoojaJar=/absolute/path/to/cooja/build/libs/cooja.jar check jar
```

On Windows, use `gradlew.bat`. Model tests have no JUnit dependency; `modelTest`
is an executable property/edge-case test suite and is included in `check`.
Compilation also needs JDOM2; Gradle resolves it, or uses the existing cache with
`--offline`. Cooja is a compile-only dependency and is not included in the output jar.

The output is `build/libs/cooja-energy-harvesting.jar`. Keep that file and
`cooja.config` in this project folder, and add this folder to Cooja's project/
extension directories. For a headless run, pass a user settings file using
`--config=/path/cooja-user.config`; that file must contain
`DEFAULT_PROJECTDIRS=/absolute/path/to/cooja-energy-harvesting`. A saved `.csc`
also records the extension requirement, but does not install it by itself:

```xml
<project EXPORT="discard">/absolute/path/to/cooja-energy-harvesting</project>
```

The plugin is named **Energy harvesting and battery**. Settings can be loaded
before starting a simulation, passed using `-Dcooja.eh.config=/path/model.properties`,
or stored in its `.csc` plugin configuration:

```xml
<plugin>org.cooja.eh.EnergyHarvestingPlugin
  <plugin_config>
    <config_file>/absolute/path/to/model.properties</config_file>
  </plugin_config>
</plugin>
```

## Configuration

See `examples/solar.properties` and `examples/csv.properties`.
Numbers use SI units indicated by the suffix; `J` means joules and `mW` milliwatts.

| Key | Default | Meaning |
|---|---:|---|
| `source` | `solar` | `constant`, `solar`, or `csv` |
| `solar.total_j` | 75 | Input energy over the synthetic day |
| `solar.duration_s` | 43200 | Duration of that synthetic day |
| `constant.power_mw` | 1.5 | Constant input power |
| `profile.csv` | unset | CSV input path, relative to the properties file |
| `battery.capacity_j` | 30 | Reservoir capacity |
| `battery.initial_j` | 15 | Initial stored energy |
| `battery.off_j` | 3 | Power permission turns off below this threshold |
| `battery.on_j` | 6 | Power permission returns at or above this threshold |
| `sample.period_s` | 15 | Energy-state update/export interval |
| `mains.nodes` | `1` | Comma-separated mote IDs with unlimited external supply |
| `consumption.mode` | `msp430` | State-integrated `msp430`, or synthetic `constant` |
| `voltage_v` | 3 | Constant voltage used by the consumption model |
| `current.cpu_modes_ma` | see example | MSP430 active/LPM current profile |
| `current.radio_tx_ma` | 17.7 | TX current component |
| `current.radio_listen_ma` | 20 | Radio on/listening/RX current component |
| `load.active_mw` | 1.2 | Synthetic load when power permission is on |
| `load.sleep_mw` | 0.05 | Synthetic load when permission is off |
| `telemetry.csv` | unset | New output file, relative to the properties file |

Use `node.2.solar.total_j=112.5`, for example, to override a battery/input key for
mote 2. Mains motes are identified by their actual mote ID, not array position.
The MSP430 mode supports MSP430 emulated motes such as Sky/Z1; other mote types
must use constant consumption until an appropriate measurement adapter is added.

CSV input is deliberately strict:

```csv
time_s,power_mw
0,0
10,1
20,0
```

Times must be finite, nonnegative and strictly increasing. Power must be finite
and nonnegative. Input power is linearly interpolated and integrated; outside
the measured time range it is zero. It is not extrapolated indefinitely.

## Test against an actual mote

The bridge example requires a working MSP430 compiler and Z1 support:

```sh
python3 scripts/smoke_test.py \
  --contiki /absolute/path/to/contiki-ng \
  --cooja /absolute/path/to/cooja \
  --case constant-gating
```

This builds the example, creates a new two-Z1 scenario and runs Cooja headlessly.
It checks telemetry, energy balance, depletion/recovery, symbol attachment and
firmware gate messages. It is a synthetic integration fixture, not a radio-network
performance experiment. It does not evaluate routing scalability or thermoelectric physics.

Run the other cases with `--case msp430-solar` and `--case firmware-owned`.
Each invocation creates a separate output directory containing the exact firmware,
extension jar, configuration, logs and `result.json`. Use `--output` to choose a
new directory. Never reuse a previous output directory.

## Model scope and limitations

- This is a reservoir/energy-budget model, not battery chemistry or voltage decay.
- The solar profile is synthetic; it has an exact integral totaling `solar.total_j`.
- CSV permits measured input from any harvesting source, but does not validate the data.
- There is no built-in, scientifically validated thermoelectric/temperature model.
- Current values are illustrative configuration defaults, not a calibration for every board.
- Losses, converter efficiency, cold-start, temperature feedback and aging are not modeled.
- Storage/load are aggregated over an update interval. Threshold crossing timing and
  saturation interactions therefore depend on the chosen update interval.
- Requested emulated load can exceed available energy in monitor-only mode; the
  difference is explicitly exported as `unserved_j`, not hidden as negative storage.
- Changes to physics/configuration require a simulation restart; running results are
  not silently reset by loading a new profile halfway through a run.

## Contributing and license

Bug reports should include Cooja/Contiki-NG commits, Java/compiler versions,
configuration, a minimal `.csc`, and logs. See `LICENSE` and `NOTICE` for plugin
and Gradle tooling licenses. Do not include private research data in issues.
