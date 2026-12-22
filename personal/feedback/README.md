# Feedback receiver

For non-container execution, install the same image decoder as the container
by running `python -m pip install Pillow==13.0.0`. Start the receiver with
`python tools/feedback_server.py --database /data/feedback.sqlite`. The delivery
worker uses the existing token-file configuration and the same SQLite database.

Configure the HTTPS proxy to allow at least 15,761,424 request body bytes and
at least 60 seconds for the client upload and upstream response. Preserve the
body and Content-Type for POST requests to `/v1/feedback`. Keep the existing
trusted-proxy and access-log settings.

Route `POST /v1/feedback/status` to the same receiver and preserve its JSON body
and Content-Type. Apply a 128-byte request body limit to this route. Forward the
receiver's status and response body without caching. Use the same trusted-proxy
and access-log settings as for submissions. The status route takes a canonical
random report UUID in `{"reportId":"…"}` and returns 200 for a committed report
or 404 while it is absent.

## Optional recent actions

Deploy the updated receiver and delivery worker together before distributing
clients that attach actions. Older receivers reject unrecognized fields.
No database migration is required. Existing reports without actions retain
their stored representation and retry behavior.

Salut v1 accepts an optional `actions` string on `bug` reports with or without
images. It contains up to 40 newline-separated events and 4,000 characters
within the shared 32 KiB JSON limit. Each app event shows elapsed milliseconds,
a fixed event name and an optional repeat count. The most recent occurrence
determines the order. The separate `steps` field remains user-entered text.
