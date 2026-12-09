"""A134 (a): the machine probe never raises and gives the facts of this machine."""
import json, os, tempfile, unittest

import code_closure
import machine


class MachineTest(unittest.TestCase):
    def test_probe_on_the_cpu(self):
        with tempfile.TemporaryDirectory() as d:
            facts = machine.probe(os.path.join(d, "not", "made"), device="cpu", ort="cpu")
        self.assertGreater(facts["cores"], 0)
        self.assertGreater(facts["ramMb"], 0)
        self.assertGreater(facts["diskFreeMb"], 0)          # the first folder that is there
        self.assertIsNone(facts["gpu"])
        self.assertEqual(json.loads(machine.line(facts)[len("machine: "):]), facts)

    def test_a_bad_device_gives_an_error_text_not_an_exception(self):
        self.assertIsNone(machine.gpu("xla"))              # not cuda, mps or cpu: no facts

    def test_the_probe_is_in_no_stage_key(self):
        self.assertIn("machine", code_closure.NO_OUTPUT)


if __name__ == "__main__":
    unittest.main()
