#!/system/bin/sh
# JDRead 鎸夐敭妗?v2 鈥斺€?璁┿€屽畬鍏ㄤ笉鍝嶅簲鏂瑰悜閿€嶇殑 App锛堜含涓滆涔︾瓑锛変篃鑳界敤閿洏鎿嶄綔
#
# 鍘熺悊锛氶敭鐩樻寜閿湪妗嗘灦灞傝蹇界暐锛屼絾鐣岄潰鏈韩鑳借Е鎽告搷浣溿€?#      杩欓噷浠?root 鐩戝惉閿洏鐨勫師濮嬫寜閿簨浠讹紝鍐嶇敤 sendevent 鍚戣Е鎽歌澶囨敞鍏ョ瓑鏁堢偣鍑?#      锛坰endevent 绾?360ms锛屾瘮 input tap 鐨?970ms 蹇竴鍊嶅锛夈€?#
# 鐢ㄦ硶锛歴h keybridge.sh [閿洏璁惧] [鏃ュ織鏂囦欢] [瑙︽懜璁惧]
#       涓嶄紶鍒欒嚜鍔ㄦ帰娴嬶紙閿洏锛歂AME 鍚?Bluetooth HID / Keyboard锛涜Е鎽革細NAME 鍚?fts_ts锛?
ARG_DEV="$1"
LOG="${2:-/data/local/tmp/keybridge.log}"
ARG_TOUCH="$3"

find_dev() {
  busybox cat /proc/bus/input/devices | busybox awk -v pat="$1" '
    /^N: Name=/ { name=$0 }
    /^H: Handlers=/ {
      if (name ~ pat) {
        for (i = 1; i <= NF; i++) if ($i ~ /^event/) { print "/dev/input/" $i; exit }
      }
    }'
}

TOUCH="$ARG_TOUCH"
[ -n "$TOUCH" ] || TOUCH="$(find_dev 'fts_ts|Touch|touchscreen')"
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
    echo "$(date +%H:%M:%S) INPUT-TAP $X,$Y  $WHY" >> "$LOG"
  fi
}

KEY() {
  input keyevent "$1"
  echo "$(date +%H:%M:%S) KEYEVENT $1  $2" >> "$LOG"
}

echo "$(date +%H:%M:%S) keybridge 鍚姩: 閿洏=${ARG_DEV:-auto} 瑙︽懜=$TOUCH" >> "$LOG"

while true; do
  DEV="$ARG_DEV"
  [ -n "$DEV" ] || DEV="$(find_dev 'Bluetooth HID|Keyboard|keyboard')"
  if [ -z "$DEV" ] || [ ! -e "$DEV" ]; then
    sleep 5
    continue
  fi
  echo "$(date +%H:%M:%S) 鐩戝惉 $DEV" >> "$LOG"
  getevent -l "$DEV" | while IFS= read -r line; do
    set -- $line
    [ "$3" = "EV_KEY" ] || continue
    [ "$5" = "DOWN" ] || continue
    case "$4" in
      # 鈥斺€?缈婚〉 / 宸﹀彸 鈥斺€?      KEY_A|KEY_PAGEUP|KEY_LEFT|KEY_DPAD_LEFT)      TAP 90 700   "涓婁竴椤? ;;
      KEY_D|KEY_PAGEDOWN|KEY_RIGHT|KEY_DPAD_RIGHT)  TAP 980 700  "涓嬩竴椤? ;;
      # 鈥斺€?涓婁笅 鈥斺€?      KEY_W|KEY_UP|KEY_DPAD_UP)                     TAP 536 260  "涓? ;;
      KEY_S|KEY_DOWN|KEY_DPAD_DOWN)                 TAP 536 1240 "涓? ;;
      # 鈥斺€?纭畾 / 鑿滃崟 鈥斺€?      KEY_ENTER|KEY_KPENTER|KEY_SPACE|KEY_DPAD_CENTER) TAP 536 700 "纭畾/鑿滃崟" ;;
      # 鈥斺€?杩斿洖 / 涓婚〉 鈥斺€?      KEY_ESC|KEY_BACKSPACE|KEY_BACK)               KEY 4 "杩斿洖" ;;
      KEY_H|KEY_HOME)                               KEY 3 "涓婚〉" ;;
      # 鈥斺€?涔︽灦锛?..6 鐩存帴鎵撳紑绗?N 鏈紙涔︽灦鍥哄畾 3 鍒?2 琛岋級鈥斺€?      KEY_1) TAP 164 374  "涔︽灦绗?鏈? ;;
      KEY_2) TAP 536 374  "涔︽灦绗?鏈? ;;
      KEY_3) TAP 888 374  "涔︽灦绗?鏈? ;;
      KEY_4) TAP 164 919  "涔︽灦绗?鏈? ;;
      KEY_5) TAP 514 966  "涔︽灦绗?鏈? ;;
      KEY_6) TAP 880 966  "涔︽灦绗?鏈? ;;
      # 鈥斺€?搴曢儴瀵艰埅 鈥斺€?      KEY_F1) TAP 137 1386 "涔︽灦" ;;
      KEY_F2) TAP 402 1386 "涔﹀煄" ;;
      KEY_F3) TAP 673 1386 "璁剧疆" ;;
      KEY_F4) TAP 941 1386 "鎴戠殑" ;;
      KEY_FILE) TAP 536 700 "物理键-文件" ;;
    esac
  done
  echo "$(date +%H:%M:%S) 璁惧鏂紑锛岄噸璇? >> "$LOG"
  sleep 3
done
