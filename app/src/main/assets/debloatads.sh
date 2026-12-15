#!/system/bin/sh
# MDM-EU debloatads.sh - Limpieza de adware, telemetria y bloatware publicitario OEM
# Paquetes objetivo (uno por PKG= para escaneo en dispositivo y shell ADB)

AD_BLOAT_PACKAGES="
com.miui.msa.global
com.miui.analytics
com.miui.daemon
com.miui.systemAdSolution
com.miui.hybrid
com.miui.hybrid.accessory
com.miui.bugreport
com.miui.yellowpage
com.xiaomi.joyose
com.xiaomi.mipicks
com.xiaomi.glgm
com.mi.globalminusscreen
com.samsung.android.game.gos
com.samsung.android.app.spage
com.samsung.android.app.tips
com.samsung.android.rubin.app
com.aura.oobe.samsung
com.aura.oobe.samsung.gl
com.ironsource.appcloud.oobe
com.ironsource.aura.oobe
com.digitalturbine.ignite
com.dti.folderlauncher
com.dti.motorola
com.LogiaGroup.LogiaDeck
com.glance.internet
com.glance.lockscreenM
com.facebook.system
com.facebook.appmanager
com.facebook.services
com.motorola.ccc.notification
com.motorola.genie
com.motorola.brapps
com.aura.oobe.motorola
com.lenovo.lsf.user
com.heytap.market
com.heytap.browser
com.nearme.statistics.rom
com.opos.cs
com.coloros.gamespace
com.oppo.quicksearchbox
com.finshell.fin
com.transsion.phoenix
com.transsion.carlcare
com.palmstore.app
com.afmobi.boomplayer
com.transsnet.store
com.google.android.feedback
com.google.mainline.telemetry
com.taboola.android
"

echo "[sh] Iniciando debloatads.sh ($(getprop ro.product.manufacturer) / Android $(getprop ro.build.version.release))"

FOUND_COUNT=0
REMOVED_COUNT=0

for pkg in $AD_BLOAT_PACKAGES; do
  if pm path "$pkg" >/dev/null 2>&1; then
    FOUND_COUNT=$((FOUND_COUNT + 1))
    if pm disable-user --user 0 "$pkg" >/dev/null 2>&1; then
      REMOVED_COUNT=$((REMOVED_COUNT + 1))
      echo "[sh] DESHABILITADO: $pkg"
    elif pm uninstall --user 0 "$pkg" >/dev/null 2>&1; then
      REMOVED_COUNT=$((REMOVED_COUNT + 1))
      echo "[sh] DESINSTALADO: $pkg"
    else
      echo "[sh] DETECTADO (sin permiso shell pm): $pkg"
    fi
  fi
done

echo "[sh] Resumen shell: detectados=$FOUND_COUNT modificados=$REMOVED_COUNT"
exit 0
