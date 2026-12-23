"""Offline checks for the passive GT6 source inventory. No adb needed."""
import io
from contextlib import redirect_stdout
from pathlib import Path
import runpy
import unittest

probe = runpy.run_path(str(Path(__file__).with_name("gt6-passive-sources.py")))
watch = runpy.run_path(str(Path(__file__).with_name("gt6-acc-watch.py")))


class PassiveTest(unittest.TestCase):
    def test_acc_events(self):
        classify = watch["event"]
        prefix = "SerialPortData: receiveData: 0xf2 0x00 0x11 0x02 0x05 "
        self.assertEqual(classify(prefix + "0x01 0xe6 "), "MCU ACC on")
        self.assertEqual(classify(prefix + "0x00 0xe7"), "MCU ACC off")
        self.assertIsNone(classify(prefix + "0x00 0xe6"))
        self.assertIsNone(classify(prefix.replace("receiveData", "sendData") + "0x00 0xe7"))
        self.assertIsNone(classify("EventService: mSupportSleep = false"))
        self.assertEqual(classify("onCmdKSW0x00_0x12Event: supportSleep = false"), "MCU sleep unsupported")

    def test_require_verified_gt6_with_recorder_off(self):
        for responses in [
            ["other"], ["GT6-CAR", "other"],
            ["GT6-CAR", probe["BUILD"], None],
            ["GT6-CAR", probe["BUILD"], "Row: 0 keyvalue=1"],
            ["GT6-CAR", probe["BUILD"], "Row: 0 keyvalue=0\nRow: 1 keyvalue=1"],
        ]:
            with self.assertRaises(SystemExit):
                probe["inspect"](lambda command: responses.pop(0))
            self.assertFalse(responses)

    def test_only_names(self):
        def shell(command):
            self.assertNotRegex(command, r"\b(am|input|start|setprop|broadcast|insert|update|delete|logcat)\b(?!-stats)")
            for prefix, reply in [
                ("getprop ro.product.model", "GT6-CAR"),
                ("getprop ro.build.display.id", probe["BUILD"]),
                ("getprop zxw.sys.data.acc_state", "1"),
                ("content query", "Row: 0 keyvalue=0" if "--projection keyvalue" in command
                 else "Row: 1 keyname=OIL_TEMP, keyvalue=private"),
                ("service list", "15 vendor.automotive.vehicle: [private]"),
                ("pm list packages", "package:com.szchoiceway.canbus2"),
                ("timeout 6 lshal", "android.hardware.automotive.vehicle@2.0::IVehicle/default"),
                ("dumpsys activity providers", "com.szchoiceway.providers.settings/SysVarProvider"),
                ("dumpsys activity broadcasts", "MCU_CAR_CAN_INFO\nprivate"),
                ("dumpsys activity broadcast-stats", None),
            ]:
                if command.startswith(prefix):
                    return reply
            self.fail(command)

        output = io.StringIO()
        with redirect_stdout(output):
            probe["inspect"](shell)
        for expected in ["OIL_TEMP", "vendor.automotive.vehicle", "IVehicle/default", "MCU_CAR_CAN_INFO",
                         "com.szchoiceway.canbus2", "com.szchoiceway.providers.settings", "unavailable"]:
            self.assertIn(expected, output.getvalue())
        self.assertNotIn("private", output.getvalue())


if __name__ == "__main__":
    unittest.main()
