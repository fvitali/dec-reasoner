// SPDX-License-Identifier: MIT
// E06-T005p: RAM totale (byte) e core disponibili, letti con OperatingSystemMXBean (la sandbox nega sysctl).
// Uso: java SysInfo.java   ->   una riga: <byte di RAM> <core>
public class SysInfo {
    public static void main(String[] a) {
        com.sun.management.OperatingSystemMXBean o = (com.sun.management.OperatingSystemMXBean) java.lang.management.ManagementFactory.getOperatingSystemMXBean();
        System.out.println(o.getTotalMemorySize() + " " + o.getAvailableProcessors());
    }
}
