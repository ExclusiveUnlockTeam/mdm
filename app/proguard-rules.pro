# Keep rules for com.mdm.agent release builds if minification is enabled later.
-keep class com.mdm.agent.api.models.** { *; }
-keep class com.mdm.agent.admin.AdminReceiver { *; }
-keep class com.mdm.agent.boot.BootReceiver { *; }
-keep class com.mdm.agent.kiosk.ManagedScreenCaptureService { *; }
-keep class com.mdm.agent.vpn.MdmVpnService { *; }
