# Extra CA certificates for the Docker build

On a network that inspects TLS (for example Cloudflare Zero Trust / WARP), Maven inside the
Docker build can't download dependencies (`PKIX path building failed`). Put that network's root
CA here as a PEM file ending in `.crt`, and the build stage will trust it.

The certificates are used only while building. They are not copied into the final image.

On a Mac, export the Cloudflare gateway CA like this:

```bash
security find-certificate -c "Gateway CA - Cloudflare" -p /Library/Keychains/System.keychain \
  > docker/certs/cloudflare-gateway.crt
```

If you're not behind such a proxy, leave this folder with only this README.

`*.crt` files here are git-ignored on purpose: each developer adds their own network's CA.
