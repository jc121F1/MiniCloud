# MC-035 synthetic HTTP fixture

Adapted from the BusyBox fixture in `client/trial.py`. The first stdout line and
HTTP 200 body at `/` are both `mc035-http-v1` followed by a newline. Change
`www/index.html` for a new build identifier. The probe fetches the page over
loopback and compares its bytes with that file. No credentials or storage needed.

## Build and check on a disposable workstation

Keep this work off the cold trial host. From this directory use Linux amd64,
Bash, GNU tar and Docker with BuildKit. The two-file context fixes timestamps
and permissions. The base pin selects the amd64 manifest of BusyBox 1.37.0-musl.

```bash
set -euo pipefail
tar --mtime=@0 --owner=0 --group=0 --mode=u=rwX,go=rX -cf - Dockerfile www/index.html |
  docker build --platform linux/amd64 --network=none --build-arg SOURCE_DATE_EPOCH=0 \
    --no-cache -t mc035-fixture:local -
docker image inspect -f '{{.Os}}/{{.Architecture}} {{.Config.User}} {{.Id}}' mc035-fixture:local
(
  id=$(docker run -d --pull=never --read-only --cap-drop=ALL --security-opt=no-new-privileges \
    -p 127.0.0.1::8080 mc035-fixture:local)
  trap 'docker rm -f "$id" >/dev/null' EXIT
  for i in {1..20}; do
    health=$(docker inspect -f '{{.State.Health.Status}}' "$id")
    if [[ $health == healthy ]]; then break; fi
    sleep 1
  done
  [[ $health == healthy ]]
  addr=$(docker port "$id" 8080/tcp)
  [[ $addr == 127.0.0.1:* ]]
  curl --noproxy '*' --max-time 5 -fsS "http://$addr/" | cmp - www/index.html
  docker logs "$id" | cmp - www/index.html
)
```

## Separate publication and qualification gate

Only after authorization, publish the reviewed build to an approved public
repository. Fetch the raw linux/amd64 manifest anonymously by digest, verify
its SHA-256 and platform, and check that its config digest matches the tested
image ID. Recheck the pulled fixture's health, response and log on a separate
workstation. Record the fixture repository and platform manifest digest for
the installer allowlist and deployment. The base digest and local image ID
cannot serve as the fixture pin.

For MC-035 set container port 8080, path `/`, and expected build `mc035-http-v1`.
Leave host port selection to MiniCloud. Keep the cold-host inventory, timing,
failure exercises and eleven receipts unchanged.
