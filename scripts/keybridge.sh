#!/system/bin/sh
# JDRead 按键桥 v3 —— 键盘按键 → 触摸/系统键（含长按语义与每 N 页全刷）
#
# 为什么需要它：京东读书等 App 的列表页完全不响应方向键，但界面能被触摸操作。
# 做法：root 读键盘原始事件（getevent），再 sendevent 注入等效触摸；同时支持长按分层动作。
#
# 用法：sh keybridge.sh [键盘设备] [日志文件] [触摸设备]
#
# 短按（<400ms 抬手触发）：
#   A/←/PageUp 上一页   D/→/PageDown 下一页   W/S 上下   回车/空格 菜单   ESC 返回   H 主页
#   1~6 书库第 N 本      F1~F4 底部导航
# 长按（≥400ms）：
#   A/←/PageUp   上一章     D/→/PageDown 下一章     回车/空格 书签
# 另外：每翻 N 页自动做一次全屏刷新（写 fb0 blank 消残影）

BB=busybox
ARG_DEV="$1"
LOG="${2:-/data/local/tmp/keybridge.log}"
ARG_TOUCH="$3"
FB=/sys/class/graphics/fb0/blank
PAGE_COUNT=0
REFRESH_EVERY=10          # 每翻多少页做一次全屏刷新
LONG_MS=400              # 长按阈值（毫秒）

find_dev() {
  WANT="$1"
  $BB cat /proc/bus/input/devices | {
    NAME=""
    while IFS= read -r line; do
      case "$line" in
        N:*Name=*) NAME="$line" ;;
        H:*Handlers=*)
          MATCH=0
          if [ "$WANT" = "kbd" ]; then
            case "$NAME" in
              *Bluetooth*HID*|*Keyboard*|*keyboard*) MATCH=1 ;;
            esac
          else
            case "$NAME" in
              *fts_ts*|*Touch*|*touch*) MATCH=1 ;;
            esac
          fi
          if [ "$MATCH" = "1" ]; then
            for tok in $line; do
              case "$tok" in
                Handlers=event*) echo "/dev/input/${tok#Handlers=}"; exit 0 ;;
                event*) echo "/dev/input/$tok"; exit 0 ;;
              esac
            done
          fi ;;
      esac
    done
  }
}

TOUCH="$ARG_TOUCH"
[ -n "$TOUCH" ] || TOUCH="$(find_dev touch)"
[ -n "$TOUCH" ] || TOUCH="/dev/input/event1"

TAP() {
  X=$1; Y=$2; WHY=$3
  if [ -e "$TOUCH" ]; then
    sendevent "$TOUCH" 3 57 1
    sendevent "$TOUCH" 3 53 "$X"
    sendevent "$TOUCH" 3 54 "$Y"
    sendevent "$TOUCH" 1 330 1
    sendevent "$TOUCH" 0 0 0
    sendevent "$TOUCH" 3 57 -1
    sendevent "$TOUCH" 0 0 0
    echo "$(date +%H:%M:%S) TAP $X,$Y  $WHY" >> "$LOG"
  else
    input tap "$X" "$Y"
    echo "$(date +%H:%M:%S) INPUTTAP $X,$Y  $WHY" >> "$LOG"
  fi
}

KEYEV() {
  input keyevent "$1"
  echo "$(date +%H:%M:%S) KEYEVENT $1  $2" >> "$LOG"
}

# 翻页后按页数触发全屏刷新（消残影）；页数从 /sdcard/.gdos/config 的 refresh_every 读
after_page_turn() {
  PAGE_COUNT=$((PAGE_COUNT + 1))
  EVERY=$($BB sed -n 's/^refresh_every=//p' /sdcard/.gdos/config 2>/dev/null)
  case "$EVERY" in
    ''|*[!0-9]*) EVERY=$REFRESH_EVERY ;;
  esac
  [ "$EVERY" -gt 0 ] 2>/dev/null || EVERY=$REFRESH_EVERY
  if [ $((PAGE_COUNT % EVERY)) -eq 0 ]; then
    # 【已停用】原先是写 /sys/class/graphics/fb0/blank 做全屏刷新，
    # 实测会在墨水屏上造成显示异常（残影/闪屏错乱），因此只记录不再动硬件。
    echo "$(date +%H:%M:%S) full-refresh skipped (每 $EVERY 页, fb0 方式已停用)" >> "$LOG"
  fi
}

# 短按动作
short_action() {
  case "$1" in
    KEY_A|KEY_PAGEUP|KEY_LEFT|KEY_DPAD_LEFT)          TAP 90 700   "上一页"; after_page_turn ;;
    KEY_D|KEY_PAGEDOWN|KEY_RIGHT|KEY_DPAD_RIGHT)      TAP 980 700  "下一页"; after_page_turn ;;
    KEY_W|KEY_UP|KEY_DPAD_UP)                          TAP 536 260  "上" ;;
    KEY_S|KEY_DOWN|KEY_DPAD_DOWN)                      TAP 536 1240 "下" ;;
    KEY_ENTER|KEY_KPENTER|KEY_SPACE|KEY_DPAD_CENTER)   TAP 536 700  "菜单" ;;
    KEY_FILE)                                          TAP 536 700  "物理键-菜单" ;;
    KEY_1) TAP 164 374  "书库第1本" ;;
    KEY_2) TAP 536 374  "书库第2本" ;;
    KEY_3) TAP 888 374  "书库第3本" ;;
    KEY_4) TAP 164 919  "书库第4本" ;;
    KEY_5) TAP 514 966  "书库第5本" ;;
    KEY_6) TAP 880 966  "书库第6本" ;;
    KEY_F1) TAP 137 1386 "书架" ;;
    KEY_F2) TAP 402 1386 "书城" ;;
    KEY_F3) TAP 673 1386 "设置" ;;
    KEY_F4) TAP 941 1386 "我的" ;;
  esac
}

# 长按动作
long_action() {
  case "$1" in
    KEY_A|KEY_PAGEUP|KEY_LEFT|KEY_DPAD_LEFT)          TAP 90 100   "上一章" ;;
    KEY_D|KEY_PAGEDOWN|KEY_RIGHT|KEY_DPAD_RIGHT)      TAP 980 100  "下一章" ;;
    KEY_ENTER|KEY_KPENTER|KEY_SPACE|KEY_DPAD_CENTER)  TAP 536 1200 "书签" ;;
  esac
}

# 立即动作（按下即响应）
instant_action() {
  case "$1" in
    KEY_ESC|KEY_BACKSPACE|KEY_BACK) KEYEV 4 "返回" ; return 0 ;;
    KEY_H|KEY_HOME)                 KEYEV 3 "主页" ; return 0 ;;
  esac
  return 1
}

echo "$(date +%H:%M:%S) keybridge 启动: 键盘=${ARG_DEV:-auto} 触摸=$TOUCH 每${REFRESH_EVERY}页全刷" >> "$LOG"

WAIT=0
LAST_KEY=""
LAST_MS=0

while true; do
  DEV="$ARG_DEV"
  [ -n "$DEV" ] || DEV="$(find_dev kbd)"
  if [ -z "$DEV" ] || [ ! -e "$DEV" ]; then
    WAIT=$((WAIT + 1))
    if [ $((WAIT % 12)) -eq 1 ]; then
      echo "$(date +%H:%M:%S) 等待键盘连接中..." >> "$LOG"
    fi
    sleep 5
    continue
  fi
  WAIT=0
  echo "$(date +%H:%M:%S) 监听 $DEV" >> "$LOG"

  getevent -l "$DEV" | while IFS= read -r line; do
    KNAME=""
    for tok in $line; do
      case "$tok" in
        KEY_*) KNAME="$tok" ;;
      esac
    done
    [ -n "$KNAME" ] || continue

    # 从 [ 12345.678901] 里取时间，换算成毫秒（Android sh 是 32 位整数，不能乘 1e6）
    TS=$($BB echo "$line" | $BB sed -n 's/^\[ *\([0-9]*\)\.\([0-9]*\)\].*/\1 \2/p')
    SEC=$($BB echo "$TS" | $BB cut -d' ' -f1)
    FRAC=$($BB echo "$TS" | $BB cut -d' ' -f2)
    [ -n "$SEC" ] || SEC=0
    [ -n "$FRAC" ] || FRAC=0
    while [ ${#FRAC} -lt 6 ]; do FRAC="${FRAC}0"; done
    NOW_MS=$((SEC * 1000 + ${FRAC%???}))
    [ "$NOW_MS" -le 0 ] && NOW_MS=$((SEC * 1000))

    case "$line" in
      *DOWN*)
        echo "$(date +%H:%M:%S) EV $KNAME DOWN" >> "$LOG"
        if instant_action "$KNAME"; then
          LAST_KEY=""
          continue
        fi
        LAST_KEY="$KNAME"
        LAST_MS="$NOW_MS"
        ;;
      *UP*)
        [ -n "$LAST_KEY" ] || continue
        [ "$KNAME" = "$LAST_KEY" ] || continue
        DUR=$((NOW_MS - LAST_MS))
        if [ "$DUR" -ge "$LONG_MS" ]; then
          echo "$(date +%H:%M:%S) EV $KNAME LONG ${DUR}ms" >> "$LOG"
          long_action "$KNAME"
        else
          echo "$(date +%H:%M:%S) EV $KNAME SHORT ${DUR}ms" >> "$LOG"
          short_action "$KNAME"
        fi
        LAST_KEY=""
        ;;
    esac
  done

  echo "$(date +%H:%M:%S) 设备断开，重试" >> "$LOG"
  sleep 3
  DEV=""
done
