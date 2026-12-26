#!/usr/bin/env python3
# SPDX-License-Identifier: MIT
"""Build the bridge demo and run a real two-Z1, headless Cooja integration test.

Requires a built modern Cooja, Java matching it, make and an MSP430 compiler.
Writes only under a NEW output directory; no existing result is overwritten.
"""
import argparse
import csv
import hashlib
import json
import pathlib
import re
import shutil
import subprocess
import sys
import time
import xml.etree.ElementTree as ET


def add(parent, name, text=None, **attrs):
    element = ET.SubElement(parent, name, attrs)
    if text is not None:
        element.text = str(text)
    return element


def scenario(firmware, project, properties, output, duration):
    root = ET.Element("simconf")
    add(root, "project", project, EXPORT="discard")
    simulation = add(root, "simulation")
    add(simulation, "title", "Energy harvesting plugin integration")
    add(simulation, "randomseed", 123456)
    add(simulation, "motedelay_us", 0)
    radio = add(simulation, "radiomedium", "org.contikios.cooja.radiomediums.UDGM")
    for key, value in [("transmitting_range", 50), ("interference_range", 60), ("success_ratio_tx", 1), ("success_ratio_rx", 1)]:
        add(radio, key, value)
    mote_type = add(simulation, "motetype", "org.contikios.cooja.mspmote.Z1MoteType")
    add(mote_type, "identifier", "z1eh")
    add(mote_type, "description", "Energy harvesting bridge demo")
    add(mote_type, "firmware", firmware, EXPORT="copy")
    interfaces = ["org.contikios.cooja.interfaces.Position", "org.contikios.cooja.interfaces.IPAddress",
                  "org.contikios.cooja.interfaces.Mote2MoteRelations", "org.contikios.cooja.interfaces.MoteAttributes",
                  "org.contikios.cooja.mspmote.interfaces.MspClock", "org.contikios.cooja.mspmote.interfaces.MspMoteID",
                  "org.contikios.cooja.mspmote.interfaces.MspButton", "org.contikios.cooja.mspmote.interfaces.Msp802154Radio",
                  "org.contikios.cooja.mspmote.interfaces.MspDefaultSerial", "org.contikios.cooja.mspmote.interfaces.MspLED",
                  "org.contikios.cooja.mspmote.interfaces.MspDebugOutput"]
    for interface in interfaces:
        add(mote_type, "moteinterface", interface)
    for node in [1, 2]:
        mote = add(simulation, "mote")
        add(mote, "breakpoints")
        position = add(mote, "interface_config", interfaces[0])
        for axis, value in [("x", (node - 1) * 5), ("y", 0), ("z", 0)]:
            add(position, axis, value)
        clock = add(mote, "interface_config", "org.contikios.cooja.mspmote.interfaces.MspClock")
        add(clock, "deviation", 1)
        identity = add(mote, "interface_config", "org.contikios.cooja.mspmote.interfaces.MspMoteID")
        add(identity, "id", node)
        add(mote, "motetype_identifier", "z1eh")
    plugin = add(root, "plugin", "org.cooja.eh.EnergyHarvestingPlugin")
    add(add(plugin, "plugin_config"), "config_file", properties)
    script = add(root, "plugin", "org.contikios.cooja.plugins.ScriptRunner")
    config = add(script, "plugin_config")
    log_path = json.dumps(str(output / "motes.log"))
    code = f'''TIMEOUT({int(duration * 1000 + 5000)});
var writer = new java.io.FileWriter({log_path});
var stopDelayMs = Math.max(1, {int(duration * 1000 + 1)} - time / 1000.0);
GENERATE_MSG(stopDelayMs, "EH_STOP");
while (msg !== "EH_STOP") {{
  writer.write(time + "\\tID:" + id + "\\t" + msg + "\\n");
  YIELD();
}}
writer.flush(); writer.close(); log.testOK();
'''
    add(config, "script", code)
    add(config, "active", "true")
    ET.indent(root)
    return ET.ElementTree(root)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--contiki", required=True, type=pathlib.Path)
    parser.add_argument("--cooja", required=True, type=pathlib.Path)
    parser.add_argument("--output", type=pathlib.Path)
    parser.add_argument("--duration", type=int, default=30)
    parser.add_argument("--case", choices=["constant-gating", "msp430-solar", "firmware-owned"], default="constant-gating")
    args = parser.parse_args()
    project = pathlib.Path(__file__).resolve().parents[1]
    contiki = args.contiki.resolve()
    cooja = args.cooja.resolve()
    output = (args.output or project / "examples/output" / time.strftime("smoke-%Y%m%d-%H%M%S")).resolve()
    output.mkdir(parents=True, exist_ok=False)
    if args.duration < 15:
        parser.error("--duration must be at least 15 seconds")
    jar = project / "build/libs/cooja-energy-harvesting.jar"
    if not jar.is_file():
        parser.error("Build the plugin jar before running this test")
    firmware = project / "examples/firmware"
    with (output / "firmware-build.log").open("w") as log:
        build = ["make", "-C", str(firmware), f"CONTIKI={contiki}", "TARGET=z1"]
        subprocess.run([*build, "clean"], stdout=log, stderr=subprocess.STDOUT, check=True)
        mode = "0" if args.case == "firmware-owned" else "1"
        subprocess.run([*build, f"PLUGIN_MODE={mode}", "-j2"], stdout=log, stderr=subprocess.STDOUT, check=True)
    elf = firmware / "build/z1/eh-demo.z1"
    saved_elf = output / "eh-demo.z1"
    shutil.copy2(elf, saved_elf)
    extension = output / "extension"
    (extension / "build/libs").mkdir(parents=True)
    saved_jar = extension / "build/libs/cooja-energy-harvesting.jar"
    shutil.copy2(jar, saved_jar)
    shutil.copy2(project / "cooja.config", extension / "cooja.config")
    properties = output / "smoke.properties"
    properties.write_text("""source=constant
constant.power_mw=2
battery.capacity_j=0.030
battery.initial_j=0.015
battery.off_j=0.003
battery.on_j=0.006
sample.period_s=1
consumption.mode=constant
load.active_mw=10
load.sleep_mw=0.05
mains.nodes=1
telemetry.csv=energy.csv
""", encoding="utf-8")
    if args.case == "msp430-solar":
        properties.write_text(f"""source=solar
solar.total_j=75
solar.duration_s={args.duration}
battery.capacity_j=30
battery.initial_j=15
battery.off_j=3
battery.on_j=6
sample.period_s=1
consumption.mode=msp430
mains.nodes=1
telemetry.csv=energy.csv
""", encoding="utf-8")
    cfg = output / "smoke.csc"
    scenario(saved_elf, extension, properties, output, args.duration).write(cfg, encoding="utf-8", xml_declaration=True)
    user_config = output / "cooja-user.config"
    # Do not let an unrelated user's default extension list affect this test.
    user_config.write_text(f"DEFAULT_PROJECTDIRS={extension}\n", encoding="utf-8")
    command = ["java", "--enable-native-access=ALL-UNNAMED", "-Djava.awt.headless=true", "-jar", str(cooja / "build/libs/cooja.jar"),
               "--no-gui", "--no-log-color", "--autostart", f"--contiki={contiki}", f"--cooja={cooja}",
               f"--config={user_config}", f"--logdir={output}", str(cfg)]
    started = time.monotonic()
    with (output / "cooja.log").open("w") as log:
        subprocess.run(command, cwd=output, stdout=log, stderr=subprocess.STDOUT, check=True, timeout=180)
    with (output / "energy.csv").open(newline="") as file:
        rows = list(csv.DictReader(file))
    node2 = [row for row in rows if row["node_id"] == "2"]
    assert len(node2) >= args.duration, "Missing periodic telemetry"
    # ELF startup initializes data before the application starts; the t=0 sample
    # can legitimately see mode=0. Test actual bridge attachment after startup.
    steady = [row for row in node2 if float(row["time_s"]) >= 2]
    expected_bridge = "firmware-owned" if args.case == "firmware-owned" else "firmware-gated"
    assert steady and all(row["bridge"] == expected_bridge for row in steady), "Firmware bridge mode mismatch"
    assert all(abs(float(row["balance_error_j"])) < 1e-8 for row in rows), "Energy balance error"
    text = (output / "motes.log").read_text()
    gates = set(re.findall(r"EH_GATE node=2[^\n]*powered=(\d)", text))
    if args.case == "constant-gating":
        assert {row["powered"] for row in node2} == {"true", "false"}, "No depletion/recovery transitions"
        assert gates == {"0", "1"}, "Firmware did not gate and recover"
    elif args.case == "msp430-solar":
        assert abs(float(node2[-1]["harvested_j"]) - 75) < 1e-6, "Solar integral mismatch"
        assert float(node2[-1]["requested_j"]) > 0, "MSP430 consumption was not measured"
    else:
        assert not gates, "Firmware-owned mode was unexpectedly gated by plugin"
        assert re.search(r"EH_BRIDGE node=2[^\n]*mode=0[^\n]*battery_mj=15000", text), "Firmware state was overwritten"
    def revision(path):
        return subprocess.check_output(["git", "-C", str(path), "rev-parse", "HEAD"], text=True).strip()
    result = {"passed": True, "case": args.case, "duration_sim_s": args.duration,
              "telemetry_last_s": float(node2[-1]["time_s"]), "wall_s": round(time.monotonic() - started, 3),
              "telemetry_rows": len(rows), "firmware_bridge": expected_bridge, "observed_gate_states": sorted(gates),
              "contiki_commit": revision(contiki), "cooja_commit": revision(cooja),
              "firmware_sha256": hashlib.sha256(saved_elf.read_bytes()).hexdigest(),
              "plugin_jar_sha256": hashlib.sha256(saved_jar.read_bytes()).hexdigest()}
    (output / "result.json").write_text(json.dumps(result, indent=2) + "\n")
    print(json.dumps({**result, "output": str(output)}))
    return 0


if __name__ == "__main__":
    sys.exit(main())
