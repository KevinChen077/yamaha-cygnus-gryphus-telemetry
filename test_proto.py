"""Unit tests for strictly read-only Cygnus Gryphus 6.5 BLE telemetry decoder."""

import unittest

from yconnect_proto import compute_checksum, parse_6b, parse_6c, verify_checksum


class TestReadOnlyTelemetryDecoder(unittest.TestCase):
    def test_checksum_roundtrip(self):
        body = bytes([0x6B, 0x02, 0x00, 0x01, 0x21])
        frame = body + bytes([compute_checksum(body)])
        self.assertTrue(verify_checksum(frame))
        self.assertFalse(verify_checksum(frame[:-1] + bytes([(frame[-1] + 1) & 0xFF])))

    def test_parse_6b_verified_fields(self):
        frame = bytearray(47)
        frame[0] = 0x6B
        frame[5:7] = (1700).to_bytes(2, "big")
        frame[7] = 45
        frame[11] = 194  # ~14.21 V
        frame[13] = 52   # ~25.4 %
        frame[19] = 115  # 85 C
        frame[41:45] = (75840).to_bytes(4, "big")  # 7584.0 km
        frame[46] = compute_checksum(bytes(frame[:46]))

        self.assertTrue(verify_checksum(bytes(frame)))
        parsed = parse_6b(bytes(frame))
        self.assertIsNotNone(parsed)
        self.assertEqual(parsed.rpm, 1700)
        self.assertEqual(parsed.speed_kmh, 45)
        self.assertAlmostEqual(parsed.battery_v, 194 * 18.75 / 256.0, places=4)
        self.assertAlmostEqual(parsed.throttle_pct, 52 * 125.0 / 256.0, places=4)
        self.assertEqual(parsed.coolant_temp_c, 85)
        self.assertAlmostEqual(parsed.odo_km, 7584.0, places=1)

    def test_parse_6c_fuel_and_crank(self):
        frame = bytearray(138)
        frame[0] = 0x6C
        frame[44] = 0x80
        frame[64:66] = (24).to_bytes(2, "big")  # 0.24 mL/s
        frame[137] = compute_checksum(bytes(frame[:137]))

        self.assertTrue(verify_checksum(bytes(frame)))
        parsed = parse_6c(bytes(frame))
        self.assertIsNotNone(parsed)
        self.assertTrue(parsed.cranking)
        self.assertEqual(parsed.fuel_raw_u16, 24)
        self.assertAlmostEqual(parsed.fuel_ml_per_s, 0.24, places=4)
        self.assertAlmostEqual(parsed.fuel_l_per_h, 0.864, places=4)

    def test_invalid_frame_rejected(self):
        self.assertIsNone(parse_6b(b"\x6B\x00"))
        self.assertIsNone(parse_6c(b"\x6C\x00"))


if __name__ == "__main__":
    unittest.main()
