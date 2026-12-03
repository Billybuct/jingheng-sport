# Sport CloudBase edge proxy

This container keeps the public CloudBase HTTPS endpoint while forwarding only `/v1` traffic to the Sport API through Caddy HTTPS. It pins the private Caddy CA instead of disabling TLS verification. It stores no account, token, or training data and logs no request bodies or authorization headers.

CloudBase settings:

- container port: `3000`
- environment: `UPSTREAM_ORIGIN=https://175-27-157-245.nip.io`
- pinned CA file: `/app/upstream-ca.crt`
- private network attachment: disabled
- public default domain: enabled

The CVM backend container publishes port `18765` only on loopback/private interfaces. Caddy is the only public upstream and terminates HTTPS with its private CA.
