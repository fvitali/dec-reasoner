// SPDX-License-Identifier: MIT
// Total RAM (bytes) and available cores, read with OperatingSystemMXBean (the sandbox denies sysctl).
// Uso: java SysInfo.java   ->   una riga: <byte di RAM> <core>
public class SysInfo {
    public static void main(String[] a) {
        com.sun.management.OperatingSystemMXBean o = (com.sun.management.OperatingSystemMXBean) java.lang.management.ManagementFactory.getOperatingSystemMXBean();
        System.out.println(o.getTotalMemorySize() + " " + o.getAvailableProcessors());
    }
}
