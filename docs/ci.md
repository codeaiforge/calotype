# CI

`ci.yml` runs on pushes to `ci/**` (a commit lands on main by fast-forward once its `ci/` run is
green) and by hand. Commits that change only `docs/` or Markdown skip it. Not on pull requests:
the repo is public and the build jobs run on the desktop runner, so a pull request from a fork
would run its code there. To check an outside contribution, push its commit to a `ci/` branch
after reading it.
`bench.yml` runs weekly and by hand. Why the build jobs run on the desktop: ADR-0038.

## The desktop runner
Needs: rustup, sccache, Docker (cargo-deny's action), git-lfs, Vulkan drivers, JDK 21.

1. Download the latest runner from github.com/actions/runner/releases into `~/actions-runner`,
   checking the SHA-256 given in the release notes.
2. Register it:
   ```sh
   T=$(gh api -X POST repos/codeaiforge/calotype/actions/runners/registration-token -q .token)
   ./config.sh --unattended --url https://github.com/codeaiforge/calotype --token "$T" \
     --name desktop --labels calotype --work _work
   ```
3. `~/actions-runner/wait-cool.sh` holds a job while the CPU package is at 80 °C or more (the
   hwmon path is the desktop's `coretemp` sensor):
   ```sh
   #!/bin/sh
   t=/sys/class/hwmon/hwmon3/temp1_input
   while [ "$(cat $t)" -ge 80000 ]; do echo "CPU $(($(cat $t)/1000)) °C, waiting to cool"; sleep 15; done
   ```
4. Add to `~/actions-runner/.env`: `ACTIONS_RUNNER_HOOK_JOB_STARTED=<runner dir>/wait-cool.sh`,
   `CARGO_BUILD_JOBS=2`, `RUSTC_WRAPPER=<home>/.cargo/bin/sccache`.
5. Run it as a user service, `~/.config/systemd/user/actions-runner.service`:
   ```ini
   [Service]
   WorkingDirectory=%h/actions-runner
   ExecStart=%h/actions-runner/run.sh
   Nice=10
   CPUQuota=200%
   Restart=always
   [Install]
   WantedBy=default.target
   ```
   then `systemctl --user enable --now actions-runner` and `loginctl enable-linger` so it runs
   without a login session.

Check it: `gh api repos/codeaiforge/calotype/actions/runners` lists `desktop` as online.
