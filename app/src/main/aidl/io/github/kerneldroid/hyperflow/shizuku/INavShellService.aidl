package io.github.kerneldroid.hyperflow.shizuku;

interface INavShellService {
    void destroy() = 16777114;
    int runCommand(String command) = 1;
    String runCommandWithOutput(String command) = 2;
    boolean supportsRemoteTransitions() = 3;
    boolean launchHomeWithTransition(
        String targetLauncherPackage,
        float targetX,
        float targetY,
        float targetW,
        float targetH,
        int durationMs,
        float cornerRadiusPx,
        int styleId
    ) = 4;
    boolean launchPackageWithTransition(
        String packageName,
        int slideDirection,
        int durationMs,
        float cornerRadiusPx,
        int styleId
    ) = 5;
    String getLastRemoteTransitionError() = 6;
    List<String> getVisibleRecentPackages(int maxCount) = 7;
    boolean stopLockTaskMode() = 8;
}
