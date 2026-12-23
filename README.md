# Exclusive Unlock · MDM-EU Android Agent (`com.mdm.agent`)

Agente Android empresarial (Device Owner / Kiosk / Red & DNS VPN / Sincronización) unificado bajo el paquete e identificador `com.mdm.agent`.

## Requisitos

- Android SDK / Compile SDK 35 (`minSdk = 28`, `targetSdk = 35`)
- JDK 17
- Gradle Wrapper (`./gradlew`)

## Compilación y pruebas

```bash
# Compilar APK debug
./gradlew assembleDebug

# Compilar APK release (R8 + reducción de recursos)
./gradlew assembleRelease

# Ejecutar pruebas unitarias JVM (paquete com.mdm.agent)
./gradlew :app:testDebugUnitTest
```

> **Firma de release:** No guardes keystores ni contraseñas en el repositorio. Para distribución fuera del entorno de construcción, firma `app-release-unsigned.apk` con tu propio keystore privado usando `apksigner` o variables de entorno seguras en tu pipeline CI. En este entorno la firma `debugConfig` (`debug.keystore`) es gestionada automáticamente por la plataforma.

## Aprovisionamiento Device Owner

### Opción A: ADB (equipos recién restablecidos sin cuentas)
```bash
adb install app-release.apk
adb shell dpm set-device-owner com.mdm.agent/.admin.AdminReceiver
```

### Opción B: Código QR / Android Enterprise
1. Restablece el dispositivo de fábrica y toca 6 veces en la pantalla de bienvenida.
2. Escanea el QR de aprovisionamiento apuntando a `com.mdm.agent.admin.AdminReceiver`.
3. `GetProvisioningModeActivity`, `AdminPolicyComplianceActivity` y `ProvisioningActivity` completan la vinculación automáticamente.

### Opción C: Instalación manual (sin QR ni ADB)
- En el primer inicio se solicita un código alfanumérico de 12 caracteres validado contra el servidor (`https://exclusiveunlock.xyz`). Tras validarse una sola vez, el estado se persiste en `EncryptedSharedPreferences`.
- Sin Device Owner siguen funcionando el filtrado DNS/VPN local, el firewall de apps y el escáner universal MDM/IT Admin.

## Permisos clave

- `POST_NOTIFICATIONS` (Android 13+): notificaciones del servicio en primer plano (`MdmVpnService`) y avisos del agente.
- `QUERY_ALL_PACKAGES`: requerido por la función principal MDM/firewall/launcher para listar, filtrar, ocultar/suspender, desinstalar y auditar apps instaladas en el dispositivo.

## Políticas y batería

- `res/xml/device_admin.xml` declara las políticas base de `DeviceAdminReceiver`; las restricciones avanzadas (`DISALLOW_*`, `setUninstallBlocked`, `setApplicationHidden`, `setLockTaskPackages`, etc.) se aplican por código en `PolicyManager`, `LocalPolicyController` y `AntiResetGuard` cuando el agente es Device Owner.
- `AntiBypassManager` utiliza alarmas inexactas (`setAndAllowWhileIdle`) con intervalo adaptativo según modo ahorro de energía, porcentaje de batería, estado de carga y `syncIntervalMinutes` para minimizar el consumo energético.

## Seguridad y red

- Tráfico HTTPS obligatorio para servidores remotos (`usesCleartextTraffic="false"`, `allowBackup="false"` y `network_security_config.xml` con HTTP permitido únicamente para `localhost`, `127.0.0.1` y `10.0.2.2`).
- Bloqueo temporal tras 5 intentos fallidos de PIN (5 minutos) en salida de kiosco y consola de mantenimiento.
- Comunicación con el servidor mediante `MyMDMApi` y verificación independiente `verifyLicenseServer` con validación TLS estándar del sistema.

