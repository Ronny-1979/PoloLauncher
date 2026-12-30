package de.ronny.pololauncher;

import java.nio.charset.StandardCharsets;

/** DAB text charsets (ETSI TS 101 756): 0 = EBU Latin, 6 = UCS-2 BE, 15 = UTF-8. */
final class DabText {
    private DabText() {}

    private static final String EBU_80 = "áàéèíìóòúùÑÇŞßĮĲâäêëîïôöûüñçşğıĳ";   // 0x80..0x9F (0x8E ¡ approximated below)
    private static final String EBU_C0 = "ÁÀÉÈÍÌÓÒÚÙŘČŠŽĐĿÂÄÊËÎÏÔÖÛÜřčšžđŀ";  // 0xC0..0xDF

    static String decode(byte[] b, int from, int to, int charset) {
        if (to <= from) return "";
        if (charset == 15) return new String(b, from, to - from, StandardCharsets.UTF_8);
        if (charset == 6) return new String(b, from, to - from, StandardCharsets.UTF_16BE);
        StringBuilder out = new StringBuilder(to - from);
        for (int i = from; i < to; i++) {
            int c = b[i] & 0xFF;
            if (c >= 0x80 && c <= 0x9F && c - 0x80 < EBU_80.length()) out.append(c == 0x8E ? '¡' : EBU_80.charAt(c - 0x80));
            else if (c >= 0xC0 && c <= 0xDF) out.append(EBU_C0.charAt(c - 0xC0));
            else out.append((char) c);
        }
        return out.toString();
    }
}
