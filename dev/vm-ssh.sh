#!/usr/bin/env bash
# Run a command in the dev VM as root, e.g. `./vm-ssh.sh journalctl -u mattermost -n 50`.
# No arguments opens a shell. The VM's host key changes on every rebuild, so it is not checked.
exec ssh -p 2222 -o StrictHostKeyChecking=no -o UserKnownHostsFile=/dev/null -o LogLevel=ERROR -o BatchMode=yes \
  root@localhost "$@"
