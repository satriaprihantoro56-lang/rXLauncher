#!/system/bin/sh
# Dijalankan saat game dibuka (mod harus ON). Nilai dari WebUI tersedia sebagai RX_<key>.
log -t rX-example "service: pkg=$GAME_PKG fov=${RX_fov:-90} nofog=${RX_nofog:-0}"
