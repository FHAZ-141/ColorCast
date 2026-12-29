package com.fhaz.coloros.extdisplay;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * Shizuku UserService running in uid=2000 (shell) process.
 * Executes ColorCast shell commands without requiring Root.
 */
public class ShellUserService extends IShellService.Stub {
    public ShellUserService() {
    }

    @Override
    public String exec(String command) {
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"sh", "-c", command});
            BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()));
            StringBuilder out = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) {
                if (out.length() > 0) out.append('\n');
                out.append(line);
            }
            p.waitFor();
            return out.toString().trim();
        } catch (Throwable t) {
            return "";
        }
    }

    @Override
    public boolean writeExecutable(String path, String content) {
        try {
            File f = new File(path);
            try (FileOutputStream fos = new FileOutputStream(f)) {
                fos.write(content.getBytes(StandardCharsets.UTF_8));
            }
            return f.setExecutable(true, false) && f.setReadable(true, false);
        } catch (Throwable t) {
            return false;
        }
    }

    @Override
    public void destroy() {
        System.exit(0);
    }
}
