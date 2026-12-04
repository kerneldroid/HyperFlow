# Shizuku / Nightzuku UserService (instantiated reflectively by server process) & AIDL contract
-keep class io.github.kerneldroid.hyperflow.shizuku.NavShellUserService { *; }
-keep class io.github.kerneldroid.hyperflow.shizuku.RemoteTransitionEngine { *; }
-keep class io.github.kerneldroid.hyperflow.shizuku.RemoteTransitionEngine$** { *; }
-keep class io.github.kerneldroid.hyperflow.shizuku.INavShellService { *; }
-keep class io.github.kerneldroid.hyperflow.shizuku.INavShellService$** { *; }

# Shizuku / Nightzuku IPC interfaces
-keep class moe.shizuku.server.** { *; }
-keep class moe.shizuku.api.** { *; }
