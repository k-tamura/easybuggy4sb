#!/usr/bin/env bash
#
# EasyBuggy Boot の docker compose 用イメージを、パッチリリース（例: 2.0.1）向けに
# build / tag / push する一括スクリプト。
# standalone配布イメージ(tamura246/easybuggy-boot)用の release-easybuggy-image.sh と
# 対になる「compose側(tamura246/easybuggy4sb-*)の担当」。
#
# 使い方:
#   ./release-compose-images.sh                 … 変更サービス(easybuggy)をbuild→確認→push
#   ./release-compose-images.sh build           … ローカルbuildだけ（pushしない）
#   ./release-compose-images.sh push            … build→push（:2.0 moving と :VERSION 不変）
#   ./release-compose-images.sh push --full     … 変更の無い自作イメージにも :VERSION を付けて揃える
#   ./release-compose-images.sh verify          … 公開後、:VERSION を pull できるか確認
#
# 前提:
#   - 先に 2.0.1 のタグ/Release を作成済み（このスクリプトは REF=2.0.1 のソースからビルドする）。
#   - :2.0.0 などの不変タグは一切上書きしない（moving tag :2.0 を前進＋ :VERSION を新規追加するだけ）。
#   - 自分のマシンで実行（git / docker / `docker login` 済み）。force系の操作は無し。
#
# 今回(2.0.1)のパッチでソースが変わったのは easybuggy のみ。keycloak/attacker-app/ollama は
# 変更が無いので既定では触らない。レジストリのタグを 2.0.1 で完全に揃えたい時だけ --full を使う
# （現 :2.0 を :2.0.1 としてコピーする。ollama はモデル同梱で巨大なので push が重い点に注意）。
set -euo pipefail

# ===== 設定（リリースごとにここだけ変える）=====
DOCKER_USER="tamura246"
VERSION="2.1.0"            # 公開する不変タグ（例: 2.1.0）
MOVING_TAG="2.1"          # docker-compose.yml が参照する moving タグ
PREV_MOVING_TAG="2.0"     # 直前のマイナーの moving タグ。マイナー昇格時、変更の無いイメージの種にする
REF="2.1.0"               # compose イメージをビルドする git ref（リリースタグ）

# 今回ソースが変わったサービス（REF から再ビルドして push）
CHANGED_SERVICES="easybuggy"
CHANGED_IMAGES="easybuggy4sb-easybuggy"
# 変更の無い自作イメージ（db=mysql, mail=python は対象外）。
# マイナー昇格（MOVING_TAG != PREV_MOVING_TAG）では :MOVING_TAG を :PREV_MOVING_TAG から
# 自動で種付けする（compose が参照するため必須）。--full のときは :VERSION も揃える。
OTHER_IMAGES="easybuggy4sb-keycloak easybuggy4sb-attacker-app easybuggy4sb-ollama-llama3.2"
# ==============================================

info(){ printf '\n\033[1;34m==> %s\033[0m\n' "$*"; }
warn(){ printf '\033[1;33m[!] %s\033[0m\n' "$*"; }
die(){  printf '\033[1;31m[x] %s\033[0m\n' "$*" >&2; exit 1; }

preflight(){
  if ! command -v docker >/dev/null 2>&1 || ! docker version >/dev/null 2>&1; then
    die "docker が使えません。Docker Desktop を起動し、Settings → Resources → WSL Integration で本ディストロを有効化してください（'docker version' が通る状態にしてから再実行）。"
  fi
  command -v git    >/dev/null || die "git が見つかりません。"
  [ -f docker-compose.yml ] || die "docker-compose.yml がありません。easybuggy4sb 直下で実行してください。"
  git rev-parse --is-inside-work-tree >/dev/null 2>&1 || die "gitリポジトリー内で実行してください。"
}

ensure_clean_tree(){
  git diff --quiet && git diff --cached --quiet \
    || die "未コミットの変更があります。先にコミット/退避してください（REF=$REF をチェックアウトするため）。"
}

ORIG_REF=""
checkout_ref(){
  git rev-parse -q --verify "$REF" >/dev/null 2>&1 \
    || die "git ref '$REF' が見つかりません。先に $VERSION をタグ付けしてから実行してください。"
  ORIG_REF="$(git symbolic-ref -q --short HEAD || git rev-parse HEAD)"
  info "ビルド元を $REF にチェックアウト（元: $ORIG_REF）"
  git checkout -q "$REF"
  trap restore_ref EXIT
}
restore_ref(){
  [ -n "$ORIG_REF" ] && git checkout -q "$ORIG_REF" 2>/dev/null \
    && info "元のブランチ($ORIG_REF)へ戻しました。" || true
}

login_check(){
  docker info 2>/dev/null | grep -q "Username:" \
    || { warn "Docker Hub 未ログイン。'docker login' を実行します。"; docker login; }
}

build_changed(){
  info "変更サービスをビルド: $CHANGED_SERVICES（compose定義上 :$MOVING_TAG としてタグ付け）"
  docker compose build $CHANGED_SERVICES
}

do_build(){
  preflight; ensure_clean_tree; checkout_ref
  build_changed
  info "ローカルビルド完了（pushはしていません）。"
}

do_push(){
  local full="${1:-}"
  preflight; ensure_clean_tree; login_check; checkout_ref
  build_changed

  echo
  warn "push内容（:$MOVING_TAG を前進 / :$VERSION を新規。:*.*.0 等の不変タグは触りません）:"
  for img in $CHANGED_IMAGES; do echo "   - $DOCKER_USER/$img  :$MOVING_TAG(moving) + :$VERSION"; done
  if [ "$MOVING_TAG" != "$PREV_MOVING_TAG" ]; then
    for img in $OTHER_IMAGES; do
      if [ "$full" = "--full" ]; then
        echo "   - $DOCKER_USER/$img  :$MOVING_TAG + :$VERSION（:$PREV_MOVING_TAG から種付け）"
      else
        echo "   - $DOCKER_USER/$img  :$MOVING_TAG（:$PREV_MOVING_TAG から種付け・composeに必須）"
      fi
    done
  elif [ "$full" = "--full" ]; then
    for img in $OTHER_IMAGES; do echo "   - $DOCKER_USER/$img  :$VERSION（現 :$MOVING_TAG のコピー）"; done
  fi
  read -r -p $'\n続行しますか？ [y/N] > ' a; [[ "$a" =~ ^[Yy]$ ]] || die "中止しました。"

  # 変更サービス: moving と 不変 の両方を push
  for img in $CHANGED_IMAGES; do
    docker tag  "$DOCKER_USER/$img:$MOVING_TAG" "$DOCKER_USER/$img:$VERSION"
    docker push "$DOCKER_USER/$img:$MOVING_TAG"
    docker push "$DOCKER_USER/$img:$VERSION"
    info "pushed: $DOCKER_USER/$img :$MOVING_TAG, :$VERSION"
  done

  # 変更の無い自作イメージの扱い:
  #  - マイナー昇格（MOVING_TAG != PREV_MOVING_TAG）: 新しい :MOVING_TAG がまだ無いので、
  #    直前の :PREV_MOVING_TAG から種付けして :MOVING_TAG を作る（compose が参照するため必須）。
  #    --full ならさらに不変の :VERSION も同じ内容で揃える。
  #  - パッチ（同じ MOVING_TAG）: :MOVING_TAG は既にあるので、--full のときだけ :VERSION を揃える。
  if [ "$MOVING_TAG" != "$PREV_MOVING_TAG" ]; then
    info "マイナー昇格: 変更の無い自作イメージの :$MOVING_TAG を :$PREV_MOVING_TAG から種付けします"
    for img in $OTHER_IMAGES; do
      docker pull "$DOCKER_USER/$img:$PREV_MOVING_TAG" >/dev/null 2>&1 \
        || { warn "pull失敗のためスキップ: $DOCKER_USER/$img:$PREV_MOVING_TAG"; continue; }
      docker tag  "$DOCKER_USER/$img:$PREV_MOVING_TAG" "$DOCKER_USER/$img:$MOVING_TAG"
      docker push "$DOCKER_USER/$img:$MOVING_TAG"
      info "seeded moving: $DOCKER_USER/$img:$MOVING_TAG (from :$PREV_MOVING_TAG)"
      if [ "$full" = "--full" ]; then
        docker tag  "$DOCKER_USER/$img:$PREV_MOVING_TAG" "$DOCKER_USER/$img:$VERSION"
        docker push "$DOCKER_USER/$img:$VERSION"
        info "tagged & pushed: $DOCKER_USER/$img:$VERSION (from :$PREV_MOVING_TAG)"
      fi
    done
  elif [ "$full" = "--full" ]; then
    for img in $OTHER_IMAGES; do
      docker pull "$DOCKER_USER/$img:$MOVING_TAG" >/dev/null 2>&1 \
        || { warn "pull失敗のためスキップ: $DOCKER_USER/$img:$MOVING_TAG"; continue; }
      docker tag  "$DOCKER_USER/$img:$MOVING_TAG" "$DOCKER_USER/$img:$VERSION"
      docker push "$DOCKER_USER/$img:$VERSION"
      info "tagged & pushed: $DOCKER_USER/$img:$VERSION"
    done
  fi

  info "push 完了。"
  warn "Docker Hub で :$VERSION と :$MOVING_TAG が更新され、:*.*.0 が元のままであることを確認してください。"
}

do_verify(){
  preflight
  info "第三者と同じ条件で :$VERSION を取得できるか確認します"
  docker logout >/dev/null 2>&1 || true
  for img in $CHANGED_IMAGES; do
    docker pull "$DOCKER_USER/$img:$VERSION" >/dev/null \
      && info "pull OK: $DOCKER_USER/$img:$VERSION" \
      || die "pull失敗: $DOCKER_USER/$img:$VERSION（push済みか・Public設定か確認）"
  done
  info "検証完了。compose全体の動作確認は、通常どおり 'docker compose up' で行ってください。"
}

cmd="${1:-all}"; opt="${2:-}"
case "$cmd" in
  build)  do_build ;;
  push)   do_push "$opt" ;;
  verify) do_verify ;;
  all)    do_build
          read -r -p $'\nビルドOK。push に進みますか？（--fullで全イメージ揃え）[y/N/full] > ' a
          case "$a" in
            [Yy])    do_push ;;
            full|FULL) do_push --full ;;
            *) warn "pushを中止しました。" ;;
          esac ;;
  *) die "使い方: $0 [build|push [--full]|verify|all]" ;;
esac
