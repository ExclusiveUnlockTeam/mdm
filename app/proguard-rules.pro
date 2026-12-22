# Keep rules for com.mdm.agent release builds with R8 shrinking enabled.
-keep class com.mdm.agent.api.models.** { *; }
-keep class com.mdm.agent.admin.*Activity { *; }
-keep class com.mdm.agent.admin.*Receiver { *; }
-keep class com.mdm.agent.boot.BootReceiver { *; }
-keep class com.mdm.agent.kiosk.KioskActivity { *; }
-keep class com.mdm.agent.maintenance.AdminActivity { *; }
-keep class com.mdm.agent.sync.*Receiver { *; }
-keep class com.mdm.agent.sync.*Service { *; }
-keep class com.mdm.agent.update.AgentUpdateReceiver { *; }
-keep class com.mdm.agent.library.LibraryInstallReceiver { *; }
-keep class com.mdm.agent.vpn.MdmVpnService { *; }

# Keep Crypto/Tink internals used by EncryptedSharedPreferences.
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
-keepclassmembers class * extends com.google.crypto.tink.shaded.protobuf.GeneratedMessageLite {
    <fields>;
}
