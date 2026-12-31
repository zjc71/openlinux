# OpenLinux guest helpers
export OPENLINUX=1
case ":$PATH:" in *:/usr/local/bin:*) ;; *) export PATH="/usr/local/bin:$PATH" ;; esac
[ -d /sdcard ] && export OPENLINUX_SHARED=/sdcard
