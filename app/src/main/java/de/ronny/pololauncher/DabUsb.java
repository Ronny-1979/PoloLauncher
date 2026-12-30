package de.ronny.pololauncher;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import android.os.Build;

import java.io.IOException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** USB access to the DAB stick (C100/DTR-100 16c0:05dc or Si4684 module 1a86:5537): find, ask for permission, claim interface 0 and its bulk endpoints. */
final class DabUsb {
    private DabUsb() {}

    static UsbDevice find(Context c) {
        UsbManager manager = (UsbManager) c.getSystemService(Context.USB_SERVICE);
        if (manager == null) return null;
        for (UsbDevice d : manager.getDeviceList().values()) if (matches(d)) return d;
        return null;
    }

    static boolean matches(UsbDevice d) {
        return isSi4684(d) || isC100(d);
    }

    static boolean isSi4684(UsbDevice d) {
        return d != null && d.getVendorId() == DabTuner.VID && d.getProductId() == DabTuner.PID;
    }

    /** wRadio C100 / DTR-100 family: 16c0:05dc is a shared V-USB id, so the bulk endpoints 0x02 and 0x82 decide. */
    static boolean isC100(UsbDevice d) {
        if (d == null || d.getVendorId() != DabC100Chip.VID || d.getProductId() != DabC100Chip.PID || d.getInterfaceCount() == 0) return false;
        UsbInterface intf = d.getInterface(0);
        boolean out = false, in = false;
        for (int i = 0; i < intf.getEndpointCount(); i++) {
            UsbEndpoint e = intf.getEndpoint(i);
            if (e.getType() != UsbConstants.USB_ENDPOINT_XFER_BULK) continue;
            if (e.getAddress() == DabC100Chip.EP_OUT) out = true;
            if (e.getAddress() == DabC100Chip.EP_IN) in = true;
        }
        return out && in;
    }

    static boolean hasPermission(Context c, UsbDevice d) {
        UsbManager manager = (UsbManager) c.getSystemService(Context.USB_SERVICE);
        return manager != null && manager.hasPermission(d);
    }

    private static long askedAt;

    /** Called from a visible activity: Android shows the permission dialog only for foreground requests, not from the service. */
    static void requestIfNeeded(Context c) {
        if (!NativeDab.enabled(c)) return;
        long now = android.os.SystemClock.elapsedRealtime();
        if (askedAt != 0 && now - askedAt < 30_000) return;
        UsbDevice d = find(c);
        if (d == null || hasPermission(c, d)) return;
        askedAt = now;
        DiagLog.add("DAB: USB-Zugriff wird angefragt");
        requestPermission(c, d);
    }

    static void requestPermission(Context c, UsbDevice d) {
        UsbManager manager = (UsbManager) c.getSystemService(Context.USB_SERVICE);
        if (manager == null) return;
        int flags = Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0;
        manager.requestPermission(d, PendingIntent.getBroadcast(c, 0,
                new Intent(UsbReport.ACTION_PERMISSION).setPackage(c.getPackageName()), flags));
    }

    /** Claimed connection; closing it releases the stick. */
    static final class Opened implements DabTuner.Transport {
        private final UsbDeviceConnection connection;
        private final Map<Integer, UsbEndpoint> endpoints;

        Opened(UsbDeviceConnection connection, Map<Integer, UsbEndpoint> endpoints) {
            this.connection = connection;
            this.endpoints = endpoints;
        }

        @Override public int write(int endpoint, byte[] data, int timeoutMs) throws IOException {
            int n = connection.bulkTransfer(ep(endpoint), data, data.length, timeoutMs);
            if (n < 0) throw new IOException(String.format(Locale.US, "Senden an 0x%02x fehlgeschlagen", endpoint));
            return n;
        }

        @Override public int read(int endpoint, byte[] buffer, int timeoutMs) throws IOException {
            int n = connection.bulkTransfer(ep(endpoint), buffer, buffer.length, timeoutMs);
            if (n < 0) throw new IOException(String.format(Locale.US, "Lesen von 0x%02x fehlgeschlagen", endpoint));
            return n;
        }

        @Override public void close() { try { connection.close(); } catch (RuntimeException ignored) { /* already closed */ } }

        private UsbEndpoint ep(int address) throws IOException {
            UsbEndpoint e = endpoints.get(address);
            if (e == null) throw new IOException(String.format(Locale.US, "Endpunkt 0x%02x fehlt", address));
            return e;
        }
    }

    static Opened open(Context c, UsbDevice d) throws IOException {
        UsbManager manager = (UsbManager) c.getSystemService(Context.USB_SERVICE);
        if (manager == null || d.getInterfaceCount() == 0) throw new IOException("Kein USB-Interface am Stick");
        UsbInterface intf = d.getInterface(0);
        Map<Integer, UsbEndpoint> eps = new HashMap<>();
        for (int i = 0; i < intf.getEndpointCount(); i++) {
            UsbEndpoint e = intf.getEndpoint(i);
            if (e.getType() == UsbConstants.USB_ENDPOINT_XFER_BULK) eps.put(e.getAddress(), e);
        }
        boolean c100 = isC100(d);
        boolean endpointsOk = c100
                ? eps.containsKey(DabC100Chip.EP_OUT) && eps.containsKey(DabC100Chip.EP_IN)
                : eps.containsKey(DabTuner.EP_COMMANDS) && eps.containsKey(DabTuner.EP_AUDIO) && eps.containsKey(DabTuner.EP_REPLIES);
        if (!endpointsOk)
            throw new IOException("Endpunkte passen nicht (gefunden: " + eps.keySet() + ")");
        UsbDeviceConnection connection = manager.openDevice(d);
        if (connection == null) throw new IOException("USB-Gerät nicht zu öffnen");
        if (!connection.claimInterface(intf, true)) {
            connection.close();
            throw new IOException("USB-Interface belegt (DABdream+ beenden)");
        }
        return new Opened(connection, eps);
    }
}
