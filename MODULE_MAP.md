# Module Map

This project maps the requested multi-module structure without changing `:app`'s existing runtime configuration, signing setup, manifest permissions, or behavior.

| Module | Type | Responsibility |
| --- | --- | --- |
| `:proto` | Kotlin/JVM lib | `@Serializable` wire contract (`CapabilityMatrix`, `CommandEnvelope`, `CommandResult`, `ProtocolJson`). No Android deps. |
| `:devicepolicy` | Android lib | Shared `DpmWrites` helpers that skip redundant `DevicePolicyManager` writes on verified API levels. Depends on no other module. |
| `:policy` | Android lib | Capability abstraction (`DeviceControl`, `PolicyStrategy`, SDK-gated `WifiPolicy` + `WifiPolicyFactory`, `CapabilityRegistry`). |
| `:core` | Android lib | Check-in/sync contracts (`ServerConfigStore`, `DeviceIdStore`, `CapabilityCollector`, `CommandDispatcher`, `CheckInCoordinator`). |
| `:kiosk` | Android lib | Lock-task contracts (`KioskController`, `LockTaskKioskController`, `StubKioskController`, `CrashLoopGuard`, `ExitPinGate`). |
| `:remote` | Android lib | Remote control skeleton (`RemoteControlSession`, `RemoteControlTierDetector`, unregistered `InputInjectionService` placeholder). |
| `:oem` | Android lib | OEM adapter contract (`OemAdapter`, `GenericOemAdapter`, parked `KnoxAdapter` without Knox SDK dep). |
| `:app` | Android app | Existing production MDM agent, provisioning activities, launcher/kiosk, VPN/DNS, sync, and signing config kept intact. |

## Notes on Optional Migrations
- `Hilt`, `Retrofit`, `DataStore`, and `WorkManager` were intentionally NOT forced into `:app` yet so the current build and dependencies stay intact and fast.
- `InputInjectionService` in `:remote` is intentionally NOT declared in `:app/src/main/AndroidManifest.xml` so no Accessibility permission is added.
