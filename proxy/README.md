# Optional FatSecret search adapter

This single-user Python 3 service requires [FatSecret Platform access](https://platform.fatsecret.com/login). A personal diary login cannot supply the application credentials. Configure the service environment with FS_CLIENT_ID, FS_CLIENT_SECRET and an independent high-entropy PROXY_TOKEN of at least 32 characters. Keep credentials outside the repository. Run python3 proxy/server.py on the server.

Expose only GET /health and POST /search through a private, rate-limited HTTPS reverse proxy to 127.0.0.1:8787. Disable request logging, enforce request timeouts and use a trusted certificate. Enter only the HTTPS origin and PROXY_TOKEN in NutriChad. The health check requests a basic OAuth token. Search sends only the query, returns up to 15 descriptions and does not persist results. Review current attribution and storage terms before deployment.

See the official [authorization guide](https://platform.fatsecret.com/docs/guides/authentication/oauth2) and [search reference](https://platform.fatsecret.com/docs/v1/foods.search).

For barcode lookup, deploy this version of the proxy alongside the Android update.
POST /search accepts a barcode and a two-letter region instead of a text query.
The [official barcode method](https://platform.fatsecret.com/docs/v3/food.find_id_for_barcode)
requires premier and barcode scopes, plus localization outside the US.
A successful basic health check does not establish access to those scopes.
Run offline tests with `python3 -B -m unittest discover -s proxy`.
