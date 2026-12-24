#!/usr/bin/env bash
# 一次性配置正式包签名：在你自己的电脑上生成 keystore，并把它写进 GitHub 仓库的 Actions Secrets。
# 密码由你在终端里输入，脚本不保存、不打印；签名私钥不会离开你的电脑（只以加密 Secret 的形式上传到 GitHub）。
#
# 前提：
#   - 装好 GitHub CLI 并登录：gh auth login
#   - 有 JDK（需要 keytool，java -version 能用就行）
#
# 用法：
#   ./scripts/setup-signing.sh                 # 默认仓库 Chenfyuan/wearclash，keystore 存到 ~/wearclash-release.jks
#   ./scripts/setup-signing.sh OWNER/REPO /path/to/release.jks
set -euo pipefail

REPO="${1:-Chenfyuan/wearclash}"
KEYSTORE="${2:-$HOME/wearclash-release.jks}"
ALIAS="wearclash"

die() { echo "错误：$*" >&2; exit 1; }

command -v gh >/dev/null || die "没找到 gh，先安装 GitHub CLI：https://cli.github.com"
command -v keytool >/dev/null || die "没找到 keytool，先安装 JDK 17+"
command -v base64 >/dev/null || die "没找到 base64"
gh auth status >/dev/null 2>&1 || die "gh 还没登录，先运行：gh auth login"
gh repo view "$REPO" >/dev/null 2>&1 || die "访问不到仓库 $REPO，检查名字和 gh 登录的账号"

echo "仓库：$REPO"
echo "keystore：$KEYSTORE"
echo

read_password() {
  local p1 p2
  while true; do
    read -r -s -p "设置 keystore 密码（至少 6 位）：" p1; echo >&2
    [ "${#p1}" -ge 6 ] || { echo "太短了，再来一次。" >&2; continue; }
    read -r -s -p "再输一次：" p2; echo >&2
    [ "$p1" = "$p2" ] && break
    echo "两次不一样，再来一次。" >&2
  done
  printf '%s' "$p1"
}

if [ -f "$KEYSTORE" ]; then
  echo "已经有 $KEYSTORE，直接用它（不会覆盖）。"
  read -r -s -p "输入这个 keystore 的密码：" WC_STOREPASS; echo
  export WC_STOREPASS
  keytool -list -keystore "$KEYSTORE" -storepass:env WC_STOREPASS -alias "$ALIAS" >/dev/null 2>&1 \
    || die "密码不对，或者 keystore 里没有别名 $ALIAS"
else
  WC_STOREPASS="$(read_password)"
  export WC_STOREPASS
  read -r -p "证书上写的名字（回车用 WearClash）：" CN
  CN="${CN:-WearClash}"
  mkdir -p "$(dirname "$KEYSTORE")"
  # PKCS12 格式的 keystore 里，key 密码和 keystore 密码相同
  keytool -genkeypair -keystore "$KEYSTORE" -storetype PKCS12 -alias "$ALIAS" \
    -keyalg RSA -keysize 4096 -validity 10000 \
    -dname "CN=${CN//,/ }" -storepass:env WC_STOREPASS -keypass:env WC_STOREPASS >/dev/null
  chmod 600 "$KEYSTORE"
  echo "已生成 $KEYSTORE"
fi

echo "正在写入仓库 Secrets…"
base64 < "$KEYSTORE" | tr -d '\n' | gh secret set WEARCLASH_KEYSTORE_BASE64 --repo "$REPO"
printf '%s' "$WC_STOREPASS" | gh secret set WEARCLASH_KEYSTORE_PASSWORD --repo "$REPO"
printf '%s' "$WC_STOREPASS" | gh secret set WEARCLASH_KEY_PASSWORD --repo "$REPO"
printf '%s' "$ALIAS"        | gh secret set WEARCLASH_KEY_ALIAS --repo "$REPO"
FP="$(keytool -list -v -keystore "$KEYSTORE" -storepass:env WC_STOREPASS -alias "$ALIAS" 2>/dev/null | grep -m1 'SHA256:' | sed 's/^[[:space:]]*//')"
unset WC_STOREPASS

echo
echo "完成，已写入 4 个 Secrets：WEARCLASH_KEYSTORE_BASE64 / _KEYSTORE_PASSWORD / _KEY_ALIAS / _KEY_PASSWORD"
echo "证书指纹（以后核对 APK 签名用）：${FP:-运行 keytool -list -v -keystore $KEYSTORE 查看}"
echo
echo "重要：请把 $KEYSTORE 和密码备份到安全的地方（比如密码管理器）。"
echo "丢了它就没法给已经安装的 WearClash 发更新，只能卸载重装。"
echo
read -r -p "现在触发一次打包吗？[Y/n] " RUN
if [ "${RUN:-Y}" != "n" ] && [ "${RUN:-Y}" != "N" ]; then
  gh workflow run build.yml --repo "$REPO" --ref main && echo "已触发，几分钟后到 https://github.com/$REPO/actions 下载签好名的 APK。"
fi
