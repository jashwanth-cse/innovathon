"""Contract checks for the local outdoor routing proxy; no network calls."""

import json
import threading
import unittest
from http.server import ThreadingHTTPServer
from unittest.mock import patch
from urllib.error import HTTPError
from urllib.request import Request, urlopen

import review_ai_proxy as proxy


class OutdoorProxyTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.server = ThreadingHTTPServer(("127.0.0.1", 0), proxy.Handler)
        cls.thread = threading.Thread(target=cls.server.serve_forever, daemon=True)
        cls.thread.start()

    @classmethod
    def tearDownClass(cls):
        cls.server.shutdown()
        cls.server.server_close()
        cls.thread.join(timeout=2)

    def post(self, path, body):
        request = Request(f"http://127.0.0.1:{self.server.server_port}{path}",
                          data=json.dumps(body).encode(), headers={"Content-Type": "application/json"})
        try:
            with urlopen(request, timeout=2) as response:
                return response.status, json.load(response)
        except HTTPError as error:
            return error.code, json.load(error)

    def test_outdoor_route_returns_bounded_plan_without_key(self):
        fixture = {"features": [{"geometry": {"type": "LineString", "coordinates": [[8.68, 49.41], [8.69, 49.42]]},
                                 "properties": {"summary": {"distance": 1200, "duration": 900},
                                                "segments": [{"steps": [{"instruction": "Turn right"}]}]}}]}
        with patch.object(proxy, "ORS_KEY", "test-key"), patch.object(proxy, "ors_post", return_value=fixture) as call:
            status, answer = self.post("/outdoor/route", {"origin": [8.68, 49.41], "destination": [8.69, 49.42]})
        self.assertEqual(200, status)
        self.assertEqual(1200, answer["distanceMeters"])
        self.assertEqual(["Turn right"], answer["steps"])
        self.assertNotIn("test-key", json.dumps(answer))
        self.assertEqual(proxy.ORS_DIRECTIONS, call.call_args.args[0])

    def test_out_of_range_coordinate_never_reaches_provider(self):
        with patch.object(proxy, "ORS_KEY", "test-key"), patch.object(proxy, "ors_post") as call:
            status, _ = self.post("/outdoor/route", {"origin": [181, 49.41], "destination": [8.69, 49.42]})
        self.assertNotEqual(200, status)
        call.assert_not_called()

    def test_consent_cannot_be_bypassed_when_key_is_absent(self):
        with patch.object(proxy, "ORS_KEY", ""), patch.object(proxy, "ors_post") as call:
            status, _ = self.post("/outdoor/discover", {"origin": [8.68, 49.41], "category": "facilities"})
        self.assertEqual(503, status)
        call.assert_not_called()


if __name__ == "__main__":
    unittest.main()
