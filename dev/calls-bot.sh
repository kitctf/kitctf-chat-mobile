#!/usr/bin/env bash
# Joins a call in the dev VM as a second participant, to test the app's Calls support.
#   ./calls-bot.sh bob -channel kitctf/pwn            # join (or start) the call in ~pwn, play speech on a loop
#   ./calls-bot.sh bob -dm alice -send echo           # call alice in a DM, send back what she says
#   ./calls-bot.sh bob -channel kitctf/pwn -send none -duration 2m
#   ./calls-bot.sh stop                               # make every running bot leave its call
# The first argument is the user the bot logs in as (through the mock IdP, so any username works).
# The bot runs inside the VM and logs to stdout; every few seconds it reports the audio it receives
# from each other participant, as `looks_like=sound|silence|nothing`. Run `calls-bot -help` in the VM
# (`./vm-ssh.sh calls-bot -help`) for all flags.
set -euo pipefail
cd "$(dirname "$0")"
user=${1:?usage: $0 <username> -channel <team/name> | -dm <username> [flags]   or   $0 stop}
shift
if [ "$user" = stop ]; then
  exec ./vm-ssh.sh 'pkill -INT -x calls-bot || true'
fi
token=$(./sso-login.sh "$user")
# Quote each argument for the remote shell.
exec ./vm-ssh.sh "MM_TOKEN=$token exec calls-bot $(printf '%q ' "$@")"
