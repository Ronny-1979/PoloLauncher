package de.ronny.pololauncher;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import android.os.Build;

import java.util.Locale;

/** Diagnose text: USB devices at the radio (e.g. the DAB stick) with IDs, interfaces and endpoints – shows which chip/protocol it uses. */
final class UsbReport {
    private static final String ACTION_PERMISSION = "de.ronny.pololauncher.USB_PERMISSION";
    private static boolean asked;

    private UsbReport() {}

    static String build(Context context) {
        StringBuilder b = new StringBuilder("USB-Geräte:\n");
        try {
            UsbManager manager = (UsbManager) context.getSystemService(Context.USB_SERVICE);
            if (manager == null || manager.getDeviceList().isEmpty()) return b.append("  keine\n\n").toString();
            boolean missing = false;
            for (UsbDevice d : manager.getDeviceList().values()) {
                boolean allowed = manager.hasPermission(d);
                if (!allowed) missing = true;
                b.append(String.format(Locale.US, "  %04x:%04x  Klasse %d/%d", d.getVendorId(), d.getProductId(),
                        d.getDeviceClass(), d.getDeviceSubclass()));
                if (allowed) b.append("  ").append(nz(d.getManufacturerName())).append(" / ").append(nz(d.getProductName()));
                b.append("\n");
                for (int i = 0; i < d.getInterfaceCount(); i++) {
                    UsbInterface in = d.getInterface(i);
                    b.append("    Interface ").append(in.getId()).append(": Klasse ").append(in.getInterfaceClass())
                            .append("/").append(in.getInterfaceSubclass()).append("/").append(in.getInterfaceProtocol()).append(" Endpunkte:");
                    for (int e = 0; e < in.getEndpointCount(); e++) {
                        UsbEndpoint ep = in.getEndpoint(e);
                        b.append(String.format(Locale.US, " 0x%02x(%s,%d)", ep.getAddress(), type(ep.getType()), ep.getMaxPacketSize()));
                    }
                    b.append("\n");
                }
                if (!allowed && !asked) {
                    asked = true;
                    request(context, manager, d);
                }
            }
            if (missing) b.append("  (Namen fehlen: USB-Zugriff erlauben und die Diagnose erneut öffnen)\n");
        } catch (Throwable error) {
            b.append("  Fehler: ").append(error.getClass().getSimpleName()).append("\n");
        }
        return b.append("\n").toString();
    }

    private static void request(Context context, UsbManager manager, UsbDevice device) {
        try {
            int flags = Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0;
            PendingIntent pi = PendingIntent.getBroadcast(context, 0,
                    new Intent(ACTION_PERMISSION).setPackage(context.getPackageName()), flags);
            manager.requestPermission(device, pi);
        } catch (Throwable ignored) { /* best effort */ }
    }

    private static String nz(String s) { return s == null ? "?" : s; }

    private static String type(int t) {
        switch (t) {
            case UsbConstants.USB_ENDPOINT_XFER_BULK: return "bulk";
            case UsbConstants.USB_ENDPOINT_XFER_INT: return "int";
            case UsbConstants.USB_ENDPOINT_XFER_ISOC: return "iso";
            default: return "ctrl";
        }
    }
}
