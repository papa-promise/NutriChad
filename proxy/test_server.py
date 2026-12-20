import unittest
from unittest.mock import patch
from urllib.parse import urlparse, parse_qs

import server


class BarcodeTest(unittest.TestCase):
    @patch("server.access", return_value="test")
    @patch("server.fetch")
    def test_russian_product(self, fetch, access):
        fetch.return_value = {"food": {"food_name": "Fixture", "servings": {"serving": [{
            "metric_serving_unit": "g", "metric_serving_amount": "100", "calories": "51"
        }]}}}
        result = server.barcode_search("4603421355351", "RU")
        url = urlparse(fetch.call_args.args[0])
        self.assertEqual(url.path, "/rest/food/barcode/find-by-id/v3")
        self.assertEqual(parse_qs(url.query), dict(barcode=["4603421355351"], region=["RU"], format=["json"]))
        access.assert_called_once_with("premier barcode localization")
        self.assertEqual(result[0]["gramsperportion"], "100")
        self.assertEqual(result[0]["calories"], "51")

    @patch("server.access", return_value="test")
    @patch("server.fetch", return_value={})
    def test_padding_and_no_match(self, fetch, access):
        self.assertEqual(server.barcode_search("00123456", "US"), [])
        self.assertIn("barcode=0000000123456", fetch.call_args.args[0])
        access.assert_called_once_with("premier barcode")
