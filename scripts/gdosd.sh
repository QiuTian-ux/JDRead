#!/system/bin/sh
# GDOS 系统助手（root 常驻）—— JDRead 电纸书 OS 的"系统服务"
#
# 职责（我们的普通 App 做不到、必须 root 才能做的事）：
#   1) 书库快照：把京东读书的 ContentDatabase.db 复制到 /sdcard/.gdos/books.db
#      （原库属 uid 19000，普通 App 读不了；快照后我们自己的桌面就能只读它）
#   2) 开书服务：监视 /sdcard/.gdos/open.cmd，收到 "open:<绝对路径>" 就按官方协议
#      唤起 ReaderActivity 直接打开该书（非导出组件，只有 root 能拉）
#   3) 状态回报：把前台包名与电量写进 /sdcard/.gdos/state.txt 给桌面显示
#
# 注意：本机系统缺 head/sed/grep 等，统一用 busybox 调用
#
# 用法（开机由 install-recovery.sh 拉起）：
#   /system/bin/sh /system/etc/gdosd.sh &

BB=busybox
DB=/data/data/com.onyx.jdread/databases/ContentDatabase.db
HOME_DIR=/sdcard/.gdos
CMD="$HOME_DIR/open.cmd"
STATE="$HOME_DIR/state.txt"
LOG=/data/local/tmp/gdosd.log
READER_PKG=com.onyx.jdread
READER_CLS=com.onyx.jdread.reader.ui.ReaderActivity
SNAP_EVERY=5

log() { echo "$(date +%H:%M:%S) $*" >> "$LOG"; }

mkdir -p "$HOME_DIR" 2>/dev/null
chmod 0777 "$HOME_DIR" 2>/dev/null
log "gdosd 启动"

i=0
while true; do
  i=$((i + 1))

  # ---- 1) 书库快照 ----
  if [ $((i % SNAP_EVERY)) -eq 1 ] && [ -f "$DB" ]; then
    if cp -f "$DB" "$HOME_DIR/books.db" 2>/dev/null; then
      chmod 0666 "$HOME_DIR/books.db" 2>/dev/null
    fi
  fi

  # ---- 2) 开书 / 系统动作请求 ----
  if [ -s "$CMD" ]; then
    REQ=$($BB head -n 1 "$CMD" 2>/dev/null)
    rm -f "$CMD" 2>/dev/null
    case "$REQ" in
      open:*)
        P=${REQ#open:}
        NAME=$($BB basename "$P")
        am start -n "$READER_PKG/$READER_CLS" \
            --es bookPath "$P" --es bookName "$NAME" \
            --ei openSource 1 --ei openType 1 >>"$LOG" 2>&1
        log "open $P"
        ;;
      settings:*)
        am start -a onyx.intent.action.SETTINGS >>"$LOG" 2>&1
        log "settings"
        ;;
      wifi:*)
        am start -a android.intent.action.WIFI_ENABLE >>"$LOG" 2>&1
        log "wifi"
        ;;
      home:*)
        am start -n com.jdread.elderhome/.HomeActivity >>"$LOG" 2>&1
        log "home"
        ;;
      refresh:*)
        # 【已停用】写 fb0 blank 触发的"全屏刷新"会造成墨水屏显示异常（残影/闪屏错乱），
        # 因此这里只记录，不再操作硬件。后续要么交给阅读器自身刷新，要么另行验证安全机制。
        log "refresh 请求：已停用 fb0 方式（避免显示异常）"
        ;;
      *)
        log "未知请求: $REQ"
        ;;
    esac
  fi

  # ---- 3) 状态回报 ----
  FG=$(dumpsys window 2>/dev/null | $BB grep -m 1 'mCurrentFocus' | $BB sed 's/.*u0 //')
  BAT=$(dumpsys battery 2>/dev/null | $BB grep -m 1 'level' | $BB sed 's/[^0-9]//g')
  echo "fg=$FG" > "$STATE"
  echo "battery=$BAT" >> "$STATE"
  chmod 0666 "$STATE" 2>/dev/null

  sleep 3
done
