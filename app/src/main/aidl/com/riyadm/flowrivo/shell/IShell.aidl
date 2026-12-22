package com.riyadm.flowrivo.shell;

interface IShell {
    void destroy() = 16777114;
    /** Returns exit code, output and errors as three strings. */
    String[] exec(String command, long timeoutMs) = 1;
}
