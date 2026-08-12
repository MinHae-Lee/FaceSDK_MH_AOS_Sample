#!/bin/sh
#
# tools/git-hooks의 hook들을 이 clone에 설치한다.
#
# git은 hook을 저장소에 담아 배포하지 못한다. `.git/hooks`는 clone으로 따라오지
# 않으므로 각자 한 번 실행해야 한다.
#
# 복사가 아니라 symlink를 건다. 복사하면 hook을 고쳤을 때 이미 설치한 사람의 사본이
# 옛것으로 남고, 그 사실을 아무도 모른다.

set -eu

repo_root=$(git rev-parse --show-toplevel)
hooks_source="$repo_root/tools/git-hooks"
hooks_target=$(git rev-parse --git-path hooks)

mkdir -p "$hooks_target"

for hook_path in "$hooks_source"/*; do
    hook_name=$(basename "$hook_path")

    # 설치 script 자신은 hook이 아니다.
    [ "$hook_name" = "install.sh" ] && continue

    chmod +x "$hook_path"
    ln -sf "$hook_path" "$hooks_target/$hook_name"
    echo "installed: $hook_name"
done
