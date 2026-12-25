#!/usr/bin/env bash
# Usage, on the host that holds the macOS VM: VM_DIR=DIR VM_USER=NAME parity/run-macos-vm.sh OUT_DIR [PLATFORM]
# Boots the macOS Tahoe KVM VM, copies this checkout into it, runs :shared:parityDesktop there with the VM's JDK, copies
# OUT_DIR/PLATFORM back and powers the VM off. VM_DIR holds the start and stop scripts and the SSH key.
set -euo pipefail
cd "$(dirname "$0")/.."
out=$(realpath -m "${1:?output directory}")
platform=${2:-macos-vm}
vm=${VM_DIR:?}
vm_user=${VM_USER:?}
ssh_port=2223
ssh_opts=(-p "$ssh_port" -i "$vm/id_ed25519_guest" -o StrictHostKeyChecking=no -o UserKnownHostsFile=/dev/null -o LogLevel=ERROR -o ConnectTimeout=5)
guest() { ssh "${ssh_opts[@]}" "$vm_user@127.0.0.1" "$@"; }

"$vm/start-macos-tahoe.sh"
trap '"$vm/stop-macos-tahoe.sh"' EXIT
for _ in $(seq 120); do guest true 2>/dev/null && break; sleep 5; done
guest true

# Git-ignored files stay here: they include the release key in .signing.
rsync -a --delete --exclude .git --filter=':- .gitignore' -e "ssh ${ssh_opts[*]}" ./ "$vm_user@127.0.0.1:idac-parity/"
guest ". ~/env.sh && cd ~/idac-parity && ./gradlew --console=plain :shared:parityDesktop -Pparity.out=\$HOME/parity-out -Pparity.platform=$platform"
mkdir -p "$out"
rsync -a -e "ssh ${ssh_opts[*]}" "$vm_user@127.0.0.1:parity-out/$platform" "$out/"
