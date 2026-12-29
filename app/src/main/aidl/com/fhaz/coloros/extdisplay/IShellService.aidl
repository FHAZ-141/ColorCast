package com.fhaz.coloros.extdisplay;

interface IShellService {
    String exec(String command) = 1;
    boolean writeExecutable(String path, String content) = 2;
    void destroy() = 16777114;
}
