package de.ronny.pololauncher;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Fast Information Channel decoder (ETSI EN 300 401): ensemble and service labels, the service components and the
 * sub-channel sizes. Reduced Java port of the decoder in DABplay+ (MIT, see THIRD_PARTY.md); announcements,
 * linkage and frequency information are left out.
 */
final class DabFic {
    static final class Component {
        final int ascty;
        final int subchannel;
        final boolean primary;
        Component(int ascty, int subchannel, boolean primary) { this.ascty = ascty; this.subchannel = subchannel; this.primary = primary; }
    }

    static final class Subchannel {
        final int id;
        final int sizeCu;
        final int bitrateKbps;
        Subchannel(int id, int sizeCu, int bitrateKbps) { this.id = id; this.sizeCu = sizeCu; this.bitrateKbps = bitrateKbps; }
    }

    private static final int CAP = 256;
    private static final int[] EEP_A = {12, 8, 6, 4};
    private static final int[] EEP_B = {27, 21, 18, 15};
    private static final int[] UEP_SIZE_CU = {
        16, 21, 24, 29, 35, 24, 29, 35, 42, 52, 29, 35, 42, 52, 32, 42, 48, 58, 70, 40, 52, 58, 70, 84, 48, 58, 70, 84, 104, 58, 70, 84,
        104, 64, 84, 96, 116, 140, 80, 104, 116, 140, 168, 96, 116, 140, 168, 208, 116, 140, 168, 208, 232, 128, 168, 192, 232, 280, 160, 208, 280, 192, 280, 416};
    private static final int[] UEP_BITRATE = {
        32, 32, 32, 32, 32, 48, 48, 48, 48, 48, 56, 56, 56, 56, 64, 64, 64, 64, 64, 80, 80, 80, 80, 80, 96, 96, 96, 96, 96, 112, 112, 112,
        112, 128, 128, 128, 128, 128, 160, 160, 160, 160, 160, 192, 192, 192, 192, 192, 224, 224, 224, 224, 224, 256, 256, 256, 256, 256, 320, 320, 320, 384, 384, 384};

    int eid = -1;
    int ecc = -1;
    String ensembleLabel;
    final Map<Long, String> services = new LinkedHashMap<>();
    final Map<Long, List<Component>> components = new LinkedHashMap<>();
    final Map<Integer, Subchannel> subchannels = new LinkedHashMap<>();
    int fibsOk;
    int fibsBad;

    /** Feeds whole FIBs (32 bytes each, e.g. the 384 bytes of one FIC frame). */
    void feed(byte[] data) {
        for (int o = 0; o + 32 <= data.length; o += 32) feedFib(data, o);
    }

    boolean feedFib(byte[] fib, int off) {
        if (!DabSuperframe.fibOk(fib, off)) { fibsBad++; return false; }
        fibsOk++;
        int i = 0;
        while (i < 30) {
            int hdr = fib[off + i] & 0xFF;
            if (hdr == 0xFF) break;
            int type = hdr >> 5;
            int len = hdr & 0x1F;
            int start = off + i + 1;
            int end = Math.min(start + len, off + 32);
            i += 1 + len;
            if (end <= start) continue;
            byte[] body = new byte[end - start];
            System.arraycopy(fib, start, body, 0, body.length);
            if (type == 0) fig0(body);
            else if (type == 1) fig1(body);
        }
        return true;
    }

    private static int u(byte[] b, int i) { return b[i] & 0xFF; }

    private void fig0(byte[] b) {
        switch (u(b, 0) & 0x1F) {
            case 0: if (b.length >= 3) eid = (u(b, 1) << 8) | u(b, 2); break;
            case 1: fig01(b); break;
            case 2: fig02(b); break;
            case 9: if (b.length >= 3) ecc = u(b, 2); break;
            default: break;
        }
    }

    private void fig1(byte[] b) {
        int ext = u(b, 0) & 0x07;
        int charset = u(b, 0) >> 4;
        if (b.length < 1 + 2 + 16) return;
        String label = DabText.decode(b, 3, 19, charset).replaceAll("\\s+$", "");
        if (ext == 0) {
            eid = (u(b, 1) << 8) | u(b, 2);
            ensembleLabel = label;
        } else if (ext == 1) {
            long sid = (u(b, 1) << 8) | u(b, 2);
            if (services.size() < CAP || services.containsKey(sid)) services.put(sid, label);
        }
    }

    private void fig01(byte[] b) {
        int i = 1;
        while (i + 3 <= b.length) {
            int id = u(b, i) >> 2;
            if ((u(b, i + 2) & 0x80) != 0) {
                if (i + 4 > b.length) break;
                int opt = (u(b, i + 2) >> 4) & 7;
                int lvl = (u(b, i + 2) >> 2) & 3;
                int size = ((u(b, i + 2) & 3) << 8) | u(b, i + 3);
                int br = opt == 0 ? size / EEP_A[lvl] * 8 : opt == 1 ? size / EEP_B[lvl] * 32 : -1;
                subchannels.put(id, new Subchannel(id, size, br));
                i += 4;
            } else {
                int t = u(b, i + 2) & 0x3F;
                subchannels.put(id, new Subchannel(id, UEP_SIZE_CU[t], UEP_BITRATE[t]));
                i += 3;
            }
        }
    }

    private void fig02(byte[] b) {
        boolean pd = ((u(b, 0) >> 5) & 1) == 1;
        int i = 1;
        while (i < b.length) {
            int sidLen = pd ? 4 : 2;
            if (i + sidLen + 1 > b.length) break;
            long sid = 0;
            for (int k = 0; k < sidLen; k++) sid = (sid << 8) | u(b, i + k);
            int n = u(b, i + sidLen) & 0x0F;
            i += sidLen + 1;
            List<Component> comps = new ArrayList<>();
            for (int k = 0; k < n; k++) {
                if (i + 2 > b.length) break;
                if ((u(b, i) >> 6) == 0) comps.add(new Component(u(b, i) & 0x3F, u(b, i + 1) >> 2, (u(b, i + 1) & 2) != 0));
                i += 2;
            }
            if (!comps.isEmpty() && (components.size() < CAP || components.containsKey(sid))) components.put(sid, comps);
        }
    }

    /** All needed parts are known for every service that has a component. */
    boolean complete() {
        if (ensembleLabel == null || components.isEmpty()) return false;
        for (Map.Entry<Long, List<Component>> e : components.entrySet()) {
            if (!services.containsKey(e.getKey())) return false;
            for (Component c : e.getValue()) if (!subchannels.containsKey(c.subchannel)) return false;
        }
        return true;
    }

    String signature() { return ensembleLabel + "/" + services.size() + "/" + components.size() + "/" + subchannels.size(); }
}
