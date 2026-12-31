# Local instance console

On the Linux host, configure [client sign-in](../client/README.md) with the least privileges you need. In a private interactive terminal run

```sh
python3 -B console/serve.py
```

Open the printed loopback address on the same machine and enter the terminal access code. Anyone with the code and local access can use this session. Keep it private, decline password saving and never forward the port. Only the Python process holds the upstream session token. The console uses no JavaScript, cookies or external assets.

Paste a workload like [example.json](../client/example.json) with a real approved image digest. Select **Create**, then **Refresh** and **Inspect** to check readiness. Use **Stop** or **Start** and refresh until the state changes. Tick **Confirm delete** beside the correct ID before selecting **Delete**.

After an uncertain create, retry the unchanged form with its original token. A new form starts a new request. Check the instance list before trying again if you lost the form. Use CLI deployment with a state file for durable recovery. Close the tab and press Ctrl+C in the terminal to stop the console. Restart it to renew an expired session.

## Verification

Run `python3 -B client/test_minicloud.py` and `python3 -B console/test_serve.py` from the repository root for offline tests.

Only on a disposable running MiniCloud with IPv4 loopback services, synthetic credentials, an empty isolated account and an approved long-running test image, run `python3 -B console/trial.py /path/to/workload.json`. The test requires Python Playwright and Chromium at `/usr/bin/chromium`. It creates, inspects, stops, starts and deletes one workload through the CLI, then another through Chromium. It compares successful methods, paths and status codes with the live generated OpenAPI specification for sign-in and all seven instance operations. It does not validate every schema or policy route. If interrupted, use `list` and clean up the trial's exact ID with `delete --id`.
