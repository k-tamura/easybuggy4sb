#!/usr/bin/env bash
#
# EasyBuggy Boot の配布用Dockerイメージを「テスト→push」まで案内する一括スクリプト。
#
# 使い方:
#   ./release-easybuggy-image.sh            … テスト→pushを順に実行
#   ./release-easybuggy-image.sh test       … ローカル動作確認だけ（buildx不要）
#   ./release-easybuggy-image.sh push       … push（buildxがあればマルチアーキ、無ければ単一アーキ）
#   ./release-easybuggy-image.sh verify     … 公開後にログアウト状態でpull確認
#
# ※ ビルドは既定で --no-cache（下の NO_CACHE）です。リリースのWARを差し替えた直後でも
#    古い層を再利用せず、確実に新しい ROOT.war を焼き込みます。
set -euo pipefail

# ===== 設定（必要に応じて編集）=====
IMAGE="tamura246/easybuggy-boot"
VERSION="2.1.0"
PORT="443"                      # 443が使用中なら 8443 などに変更
DOCKERFILE="Dockerfile.standalone"
PLATFORMS="linux/amd64,linux/arm64"
TEST_TAG="${IMAGE}:_localtest"
TEST_NAME="easybuggy-localtest"
# 再リリース（WAR差し替え）時は必ずキャッシュ無効でビルドする。
# Dockerfileの `ADD <url>/ROOT.war` はURL文字列でキャッシュされ、
# リリースのWARを差し替えても古い層を再利用してしまうため、--no-cacheで強制再取得する。
# 通常ビルドを速くしたい時だけ NO_CACHE="" にする。
NO_CACHE="--no-cache"
# ===================================

info(){ printf '\n\033[1;34m==> %s\033[0m\n' "$*"; }
warn(){ printf '\033[1;33m[!] %s\033[0m\n' "$*"; }
die(){  printf '\033[1;31m[x] %s\033[0m\n' "$*" >&2; exit 1; }

# docker と Dockerfile だけ確認（buildxはpushのときだけ）
preflight(){
  if ! command -v docker >/dev/null 2>&1 || ! docker version >/dev/null 2>&1; then
    die "docker が使えません。Docker Desktop を起動し、Settings → Resources → WSL Integration で本ディストロを有効化してください（'docker version' が通る状態にしてから再実行）。"
  fi
  [ -f "$DOCKERFILE" ] || die "$DOCKERFILE がカレントディレクトリにありません。このスクリプトと同じ場所に置いてください。"
}

has_buildx(){ docker buildx version >/dev/null 2>&1; }

do_test(){
  preflight
  info "ローカル（単一アーキ）でビルドします: $TEST_TAG (VER=$VERSION) ${NO_CACHE:+[キャッシュ無効]}"
  docker build $NO_CACHE --build-arg "VER=${VERSION}" -f "$DOCKERFILE" -t "$TEST_TAG" .

  info "コンテナーを起動します（ポート ${PORT} → 443）"
  docker rm -f "$TEST_NAME" >/dev/null 2>&1 || true
  if ! docker run -d --name "$TEST_NAME" -p "${PORT}:443" "$TEST_TAG" >/dev/null; then
    die "起動に失敗。ポート ${PORT} が使用中かもしれません。スクリプト上部の PORT を 8443 などに変えて再実行してください。"
  fi

  local url="https://localhost"; [ "$PORT" = "443" ] || url="https://localhost:${PORT}"
  info "ブラウザで ${url} を開いて確認してください:"
  echo "    - トップページが表示される（自己署名証明書の警告は『続行』で）"
  echo "    - 「文字列反転」画面でXSSが動く"
  echo "    - ★今回の修正点：ファイルアップロード系の機能が正常に動く"
  read -r -p $'\n確認できたら Enter（コンテナーを停止します） > ' _
  docker rm -f "$TEST_NAME" >/dev/null
  info "ローカル確認OK。コンテナーを停止しました。"
}

do_push(){
  preflight
  info "Docker Hub ログイン状態を確認します"
  docker info 2>/dev/null | grep -q "Username:" || {
    warn "未ログインのようです。'docker login' を実行します。"
    docker login
  }

  if has_buildx; then
    info "buildx を使い、マルチアーキ(${PLATFORMS})でビルド＆push します: ${IMAGE}:${VERSION} / :latest"
    docker buildx inspect easybuggy-builder >/dev/null 2>&1 \
      && docker buildx use easybuggy-builder \
      || docker buildx create --use --name easybuggy-builder
    docker buildx build \
      $NO_CACHE \
      --platform "$PLATFORMS" \
      --build-arg "VER=${VERSION}" \
      -f "$DOCKERFILE" \
      -t "${IMAGE}:${VERSION}" -t "${IMAGE}:latest" \
      --push .
  else
    warn "buildx が無いため、単一アーキ（このPCのCPU）でビルド＆pushします。"
    warn "Apple Silicon(arm64)の読者にも配布したい場合は、後述の方法でbuildxを入れてから push し直してください。"
    docker build $NO_CACHE --build-arg "VER=${VERSION}" -f "$DOCKERFILE" \
      -t "${IMAGE}:${VERSION}" -t "${IMAGE}:latest" .
    docker push "${IMAGE}:${VERSION}"
    docker push "${IMAGE}:latest"
  fi

  info "push 完了。"
  warn "次は手作業: Docker Hub で ${IMAGE} を Public に設定（Settings → Visibility → Public）。"
  warn "その後  ./$(basename "$0") verify  で公開確認できます。"
}

do_verify(){
  preflight
  info "ログアウトして、第三者と同じ条件で pull します"
  docker logout >/dev/null 2>&1 || true
  docker rm -f "$TEST_NAME" >/dev/null 2>&1 || true
  docker run -d --name "$TEST_NAME" -p "${PORT}:443" "${IMAGE}:latest" >/dev/null \
    || die "pull/起動に失敗。Public設定が済んでいるか、イメージ名/タグを確認してください。"
  local url="https://localhost"; [ "$PORT" = "443" ] || url="https://localhost:${PORT}"
  info "OK。${url} が開ければ公開成功です。"
  read -r -p $'確認できたら Enter（コンテナーを停止します） > ' _
  docker rm -f "$TEST_NAME" >/dev/null
  info "検証完了。"
}

case "${1:-all}" in
  test)   do_test ;;
  push)   do_push ;;
  verify) do_verify ;;
  all)    do_test; read -r -p $'\nローカル確認OK。push に進みますか？ [y/N] > ' a; [[ "$a" =~ ^[Yy]$ ]] && do_push || warn "pushを中止しました。" ;;
  *) die "使い方: $0 [test|push|verify|all]" ;;
esac
