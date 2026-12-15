import tempfile
import unittest
from pathlib import Path
import latency

class AcousticTest(unittest.TestCase):
    def test_delay_and_missing_output(self):
        with tempfile.TemporaryDirectory() as tmp:
            path=Path(tmp)/"test.wav"
            latency.generate(path,count=4,delay_ms=37.5)
            self.assertEqual(latency.analyze(path),[37.5]*4)
            latency.generate(path,count=3)
            with self.assertRaises(ValueError):
                latency.analyze(path,mono=True)

if __name__=="__main__":
    unittest.main()
