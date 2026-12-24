package com.tvinpick.phoneinfo;

import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** Чистые функции без Android: их проверяют обычные тесты. */
final class Fmt {
    private Fmt() { }

    static String bytes(long b) {
        if (b < 1024) return b + " Б";
        if (b < 1024L * 1024) return String.format(Locale.US, "%.1f КБ", b / 1024.0);
        if (b < 1024L * 1024 * 1024) return String.format(Locale.US, "%.1f МБ", b / 1048576.0);
        return String.format(Locale.US, "%.2f ГБ", b / 1073741824.0);
    }

    /** Накопители продаются в десятичных гигабайтах: 256 ГБ = 256·10⁹. */
    static String disk(long b) {
        double g = b / 1e9;
        return g >= 1000 ? String.format(Locale.US, "%.1f ТБ", g / 1000) : Math.round(g) + " ГБ";
    }

    /** Система видит чуть меньше памяти, чем стоит в телефоне: 11.2 → 12 ГБ. */
    static int ramGb(long total) {
        double g = total / 1073741824.0;
        for (int size : new int[]{1, 2, 3, 4, 6, 8, 12, 16, 18, 24, 32}) if (g <= size) return size;
        return (int) Math.ceil(g);
    }

    static String duration(long ms) {
        long m = ms / 60000;
        return (m / 1440) + " д " + (m / 60 % 24) + " ч " + (m % 60) + " мин";
    }

    static String ghz(long khz) { return String.format(Locale.US, "%.2f ГГц", khz / 1e6); }

    /** Группирует ядра по максимальной частоте, быстрые первыми: «1 × 3.19 ГГц + 3 × 2.75 ГГц». */
    static String clusters(long[] maxKhz) {
        TreeMap<Long, Integer> groups = new TreeMap<>((a, b) -> Long.compare(b, a));
        for (long f : maxKhz) if (f > 0) groups.merge(f, 1, Integer::sum);
        StringBuilder s = new StringBuilder();
        for (Map.Entry<Long, Integer> e : groups.entrySet()) {
            if (s.length() > 0) s.append(" + ");
            s.append(e.getValue()).append(" × ").append(ghz(e.getKey()));
        }
        return s.toString();
    }

    /** Ёмкость при 100% по текущему остатку. 0 — данным нельзя верить. */
    static int realCapacity(long chargeUah, int levelPercent, double designMah) {
        if (chargeUah <= 0 || levelPercent < 20 || designMah <= 0) return 0;
        double full = chargeUah / 1000.0 * 100 / levelPercent;
        return full < designMah * 0.4 || full > designMah * 1.2 ? 0 : (int) Math.round(full);
    }

    static String vulkan(int v) { return (v >> 22 & 0x7f) + "." + (v >> 12 & 0x3ff) + "." + (v & 0xfff); }

    static String hdr(int[] types) {
        String[] names = {"", "Dolby Vision", "HDR10", "HLG", "HDR10+"};
        StringBuilder s = new StringBuilder();
        for (int t : types) s.append(s.length() > 0 ? ", " : "").append(t > 0 && t < names.length ? names[t] : "тип " + t);
        return s.length() > 0 ? s.toString() : "нет";
    }

    static String audioDevice(int type) {
        switch (type) {
            case 1: return "разговорный динамик";
            case 2: return "динамик";
            case 3: return "проводная гарнитура";
            case 4: return "проводные наушники";
            case 7: return "Bluetooth для звонков";
            case 8: return "Bluetooth для музыки";
            case 15: return "микрофон";
            case 18: return "звук звонка";
            case 22: return "USB-гарнитура";
            default: return "тип " + type;
        }
    }

    static String chip(String soc) {
        switch (soc) {
            case "SM8350": return "Snapdragon 888";
            case "SM8450": return "Snapdragon 8 Gen 1";
            case "SM8475": return "Snapdragon 8+ Gen 1";
            case "SM8550": return "Snapdragon 8 Gen 2";
            case "SM8650": return "Snapdragon 8 Gen 3";
            case "SM8750": return "Snapdragon 8 Elite";
            default: return soc;
        }
    }

    static String fileName(String model, String stamp) {
        String m = model.replaceAll("[^A-Za-z0-9]+", "_").replaceAll("^_+|_+$", "");
        return "phone_info_" + (m.isEmpty() ? "" : m + "_") + stamp + ".txt";
    }

    /** Отчётом делятся с другими, поэтому личные номера устройства в него не попадают. */
    static String maskProp(String line) {
        int split = line.indexOf("]: [");
        if (split < 0) return line;
        String key = line.substring(0, split).toLowerCase(Locale.US);
        boolean secret = key.matches(".*(serial|imei|meid|imsi|iccid|msisdn|mac_?addr|btmac|wifimac|\\.mac$|\\.psn|\\.sn$|cpuid).*");
        return secret && !line.endsWith("[]") ? line.substring(0, split) + "]: [скрыто]" : line;
    }
}
