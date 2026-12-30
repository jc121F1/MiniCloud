# Single-host development install

Use one trusted Linux x86-64 host and one operator. Install Python 3.10+ with
OpenSSL, Docker Engine (local Unix socket at `/var/run/docker.sock`) and Docker
Compose v2 with `up --wait`. Allow outbound downloads from Docker Hub, Gradle,
GitHub and Maven repositories. Reserve loopback TCP ports 7070–7072 and
several GB of free space for Docker. From a trusted checkout run

```sh
python3 install/setup.py
```

The installer builds the control plane with the Gradle wrapper inside Java 25,
checks DynamoDB Local via ListTables and checks that anonymous requests to
all three APIs fail with 401. At the prompt choose a new email and unique
development password. Keep them in a password manager. The installer creates
the account, signs in and calls `GET /v1/instances`. Success prints only the
owner and account IDs. Repeating the command signs in and lists again.
The installer does not change normal registration or grant a global admin role.

To let accounts launch your own image, approve its registry digest. The
installer remembers approvals and restarts only the control plane.

```sh
python3 install/setup.py --allow-image registry.example/hello@sha256:<digest>
```

Approvals only add up. There is no command to withdraw one yet.

Then use the [command-line client](../client/README.md) to deploy. A control.jar
cached by an earlier version accepts the approval but has no diagnostics route,
so `logs` and failure diagnostics do not work until you refresh it. The steps
are at the end of this guide.

For a separate login and protected list, from the checkout run

```sh
python3 -B - <<'PY'
from getpass import getpass
from install.setup import api
status, session = api(7071, "/users/login", {"email": getpass("Email: "), "password": getpass()})
if status != 200:
    raise SystemExit(f"Login failed (HTTP {status})")
print(api(7070, "/v1/instances", token=session["token"]))
PY
```

## Trust and limits

This is disposable development infrastructure. Docker socket access gives the
control plane host-level privileges. Only run trusted code on this machine.
Auth (7071), instances (7070) and policies (7072) use loopback HTTP. Local
processes can still register accounts. Keep other clients off the host during
setup. The database has no published port. It uses dummy development keys
and a single local file, without replication, backups or production durability.
The installer records the original identity independently of application
ownership transfers. It cannot reset a password or restore transferred rights.

## Resume and remove

Keep `~/.local/share/minicloud-dev` private (0700). It contains the cached
control.jar, data directory, lock and installation.json. The record stores
a random Compose project, login email and immutable IDs. While creation is
uncertain it also holds a salted password verifier, removed upon confirmation.
Never edit it or copy it separately from the data. Reuse the same checkout
and Linux account. Reruns reuse the packaged JAR and do not upgrade code.

* If setup is interrupted or a response is lost, repeat the same command
  and enter the original credentials. A simultaneous run exits with a conflict.
* For missing Docker, check `docker info` and `docker compose version`. Resolve
  occupied ports without stopping unrelated services. Check disk space and
  write access to the private directory. The build times out after 20 minutes.
* If metadata or startup fails, inspect `docker logs minicloud-dev-metadata`
  and `docker logs minicloud-dev-control`. Fix the underlying issue and rerun.
  If identity or database files are missing, stop and recover the complete
  directory from a consistent copy. Do not initialize over existing data.
* To remove the two containers and their network while retaining state, run
  the following from the checkout. First remove any workloads via the API.
  Only discard the private directory separately if intentionally abandoning
  **all** accounts and records. Docker may retain cached images.

```sh
export MC_HOME="$HOME/.local/share/minicloud-dev"
export MC_UID="$(id -u)"
project=$(python3 -c 'import json, os; print(json.load(open(os.environ["MC_HOME"] + "/installation.json"))["project"])') &&
docker --host unix:///var/run/docker.sock compose --env-file /dev/null -p "$project" -f install/compose.yaml down
```

Run offline checks with `python3 -B install/test_setup.py`. The control plane
now accepts `MINICLOUD_METADATA_ENDPOINT` and still defaults to
`http://localhost:8000` outside this deployment. No API or table schema changes.

First claim and uncertain retries check the local user table through the
metadata container. The installer reads only matching IDs, confirms the
account points back to that owner and refuses an incomplete scan (one DynamoDB
page maximum). Routine logins use the API.

New accounts, owners and both uniqueness records commit together in one
DynamoDB transaction. If the control plane stops or a reply is lost, rerun
with the original credentials. The installer can resume a committed claim
or retry an uncommitted one. This does not repair older orphan records.
An existing cached JAR keeps its previous behavior. To pick up this change,
run the Compose down command above and keep all workloads. Move only
`control.jar` out of the private directory and rerun setup from the updated
checkout with the original state.
