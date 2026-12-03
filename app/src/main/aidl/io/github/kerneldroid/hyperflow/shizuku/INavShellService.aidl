package io.github.kerneldroid.hyperflow.shizuku;

interface INavShellService {
    void destroy() = 16777114;
    int runCommand(String command) = 1;
    String runCommandWithOutput(String command) = 2;
}
