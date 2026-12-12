#!/usr/bin/env bash
set -euo pipefail

args=(--pr "$DELIVERY_PR" --head "$SOURCE_SHA" --code "$VERSION_CODE" --name "$VERSION_NAME")
case "$GITHUB_EVENT_NAME" in
  workflow_run)
    if [[ $# == 1 ]]; then
      args+=(--release-id "$1")
    fi
    python3 tools/auto_delivery.py recheck "${args[@]}" --run "$VERIFICATION_RUN" --approval "$APPROVAL_ID"
    ;;
  push)
    python3 tools/auto_delivery.py manual-recheck "${args[@]}"
    ;;
  *)
    exit 1
    ;;
esac
