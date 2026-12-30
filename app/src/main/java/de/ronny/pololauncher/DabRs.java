package de.ronny.pololauncher;

import java.util.ArrayList;
import java.util.List;

/**
 * Reed-Solomon over GF(2^8) as used by DAB+ (ETSI TS 102 563): RS(120,110), polynomial 0x11D, roots alpha^0..alpha^9.
 * Java port of the decoder in DABplay+ (MIT, see THIRD_PARTY.md). Corrects up to 5 byte errors per codeword.
 */
final class DabRs {
    private final int nsym;
    private final int[] exp = new int[512];
    private final int[] log = new int[256];
    private int[] generator;

    DabRs() { this(10); }

    DabRs(int nsym) {
        this.nsym = nsym;
        int x = 1;
        for (int i = 0; i < 255; i++) {
            exp[i] = x;
            log[x] = i;
            x <<= 1;
            if ((x & 0x100) != 0) x ^= 0x11D;
        }
        for (int i = 255; i < 512; i++) exp[i] = exp[i - 255];
    }

    private int mul(int a, int b) { return a == 0 || b == 0 ? 0 : exp[log[a] + log[b]]; }
    private int div(int a, int b) { return a == 0 ? 0 : exp[(log[a] + 255 - log[b]) % 255]; }
    private int pow(int a, int p) { return exp[Math.floorMod(log[a] * p, 255)]; }
    private int inv(int a) { return exp[255 - log[a]]; }

    private int polyEval(int[] p, int x) {
        int y = p[0];
        for (int i = 1; i < p.length; i++) y = mul(y, x) ^ p[i];
        return y;
    }

    private int[] polyScale(int[] p, int x) {
        int[] r = new int[p.length];
        for (int i = 0; i < p.length; i++) r[i] = mul(p[i], x);
        return r;
    }

    private int[] polyAdd(int[] p, int[] q) {
        int[] r = new int[Math.max(p.length, q.length)];
        for (int i = 0; i < p.length; i++) r[i + r.length - p.length] = p[i];
        for (int i = 0; i < q.length; i++) r[i + r.length - q.length] ^= q[i];
        return r;
    }

    private int[] polyMul(int[] p, int[] q) {
        int[] r = new int[p.length + q.length - 1];
        for (int j = 0; j < q.length; j++) for (int i = 0; i < p.length; i++) r[i + j] ^= mul(p[i], q[j]);
        return r;
    }

    private static int[] reversed(int[] a) {
        int[] r = new int[a.length];
        for (int i = 0; i < a.length; i++) r[i] = a[a.length - 1 - i];
        return r;
    }

    private int[] generator() {
        if (generator == null) {
            int[] g = {1};
            for (int i = 0; i < nsym; i++) g = polyMul(g, new int[]{1, pow(2, i)});
            generator = g;
        }
        return generator;
    }

    /** Systematic encoding: the message followed by nsym parity bytes (used by the tests). */
    byte[] encode(byte[] msg) {
        int[] out = new int[msg.length + nsym];
        for (int i = 0; i < msg.length; i++) out[i] = msg[i] & 0xFF;
        int[] g = generator();
        for (int i = 0; i < msg.length; i++) {
            int c = out[i];
            if (c != 0) for (int j = 1; j < g.length; j++) out[i + j] ^= mul(g[j], c);
        }
        byte[] r = new byte[out.length];
        for (int i = 0; i < r.length; i++) r[i] = i < msg.length ? msg[i] : (byte) out[i];
        return r;
    }

    private int[] syndromes(int[] cw) {
        int[] s = new int[nsym + 1];
        for (int i = 1; i <= nsym; i++) s[i] = polyEval(cw, pow(2, i - 1));
        return s;
    }

    private static boolean allZero(int[] a) {
        for (int v : a) if (v != 0) return false;
        return true;
    }

    boolean check(byte[] cw) {
        int[] c = new int[cw.length];
        for (int i = 0; i < c.length; i++) c[i] = cw[i] & 0xFF;
        return allZero(syndromes(c));
    }

    /** Corrects cw in place. Returns the number of corrected bytes, or -1 if uncorrectable. */
    int decode(byte[] cw) {
        int[] msg = new int[cw.length];
        for (int i = 0; i < msg.length; i++) msg[i] = cw[i] & 0xFF;
        int[] synd = syndromes(msg);
        if (allZero(synd)) return 0;

        int[] errLoc = {1};
        int[] oldLoc = {1};
        for (int i = 0; i < nsym; i++) {
            int k = i + 1;
            int delta = synd[k];
            for (int j = 1; j < errLoc.length; j++) delta ^= mul(errLoc[errLoc.length - 1 - j], synd[k - j]);
            int[] shifted = new int[oldLoc.length + 1];
            System.arraycopy(oldLoc, 0, shifted, 0, oldLoc.length);
            oldLoc = shifted;
            if (delta != 0) {
                if (oldLoc.length > errLoc.length) {
                    int[] newLoc = polyScale(oldLoc, delta);
                    oldLoc = polyScale(errLoc, inv(delta));
                    errLoc = newLoc;
                }
                errLoc = polyAdd(errLoc, polyScale(oldLoc, delta));
            }
        }
        int lead = 0;
        while (lead < errLoc.length && errLoc[lead] == 0) lead++;
        int[] trimmed = new int[errLoc.length - lead];
        System.arraycopy(errLoc, lead, trimmed, 0, trimmed.length);
        errLoc = trimmed;
        int errs = errLoc.length - 1;
        if (errs * 2 > nsym) return -1;

        int[] rev = reversed(errLoc);
        List<Integer> errPos = new ArrayList<>();
        for (int i = 0; i < msg.length; i++) if (polyEval(rev, pow(2, i)) == 0) errPos.add(msg.length - 1 - i);
        if (errPos.size() != errs) return -1;

        int[] coefPos = new int[errPos.size()];
        for (int i = 0; i < coefPos.length; i++) coefPos[i] = msg.length - 1 - errPos.get(i);
        int[] eLoc = {1};
        for (int p : coefPos) eLoc = polyMul(eLoc, polyAdd(new int[]{1}, new int[]{pow(2, p), 0}));
        int[] prod = polyMul(reversed(synd), eLoc);
        int evalLen = eLoc.length;
        int[] tail = new int[evalLen];
        System.arraycopy(prod, prod.length - evalLen, tail, 0, evalLen);
        int[] errEval = reversed(tail);
        int[] x = new int[coefPos.length];
        for (int i = 0; i < x.length; i++) x[i] = pow(2, -(255 - coefPos[i]));
        int[] e = new int[msg.length];
        int[] errEvalRev = reversed(errEval);
        for (int i = 0; i < x.length; i++) {
            int xiInv = inv(x[i]);
            int locPrime = 1;
            for (int j = 0; j < x.length; j++) if (j != i) locPrime = mul(locPrime, 1 ^ mul(xiInv, x[j]));
            if (locPrime == 0) return -1;
            int y = mul(x[i], polyEval(errEvalRev, xiInv));
            e[errPos.get(i)] = div(y, locPrime);
        }
        for (int i = 0; i < msg.length; i++) msg[i] ^= e[i];
        if (!allZero(syndromes(msg))) return -1;
        for (int i = 0; i < msg.length; i++) cw[i] = (byte) msg[i];
        return errs;
    }
}
