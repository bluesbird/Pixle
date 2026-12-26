from unittest.mock import patch

from backend.tests.support import ApiTestCase


@patch("backend.app.main.MIN_APP_VERSION", 5)
class AppVersionTests(ApiTestCase):
    def daily(self, version):
        return self.client.get("/api/puzzles/daily", headers={"X-Pixle-App-Version": version})

    def test_an_app_below_the_minimum_version_is_refused(self):
        response = self.daily("4")
        self.assertError(response, 426, "app_outdated")
        self.assertEqual(response.headers["cache-control"], "no-store")

    def test_the_minimum_version_and_later_ones_are_answered(self):
        for version in ("5", "6"):
            with self.subTest(version):
                self.assertEqual(self.daily(version).status_code, 200)

    def test_requests_without_a_readable_version_are_answered(self):
        self.assertEqual(self.client.get("/api/puzzles/daily").status_code, 200)
        for version in ("", "old", "1.0", "4" * 5000):
            with self.subTest(version[:10]):
                self.assertEqual(self.daily(version).status_code, 200)
