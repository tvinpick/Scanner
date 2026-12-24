package com.tvinpick.phoneinfo;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class FmtTest {
    @Test public void ram() {
        assertEquals(12, Fmt.ramGb((long) (11.2 * 1073741824L)));
        assertEquals(8, Fmt.ramGb(8L * 1073741824L));
    }

    @Test public void disk() {
        assertEquals("256 ГБ", Fmt.disk(256_000_000_000L));
        assertEquals("1.0 ТБ", Fmt.disk(1_000_000_000_000L));
    }

    @Test public void clustersFastFirst() {
        assertEquals("1 × 3.19 ГГц + 3 × 2.75 ГГц + 4 × 2.02 ГГц", Fmt.clusters(new long[]{
                2016000, 2016000, 2016000, 2016000, 2745600, 2745600, 2745600, 3187200}));
        assertEquals("", Fmt.clusters(new long[]{0, 0}));
    }

    @Test public void batteryCapacity() {
        assertEquals(4600, Fmt.realCapacity(2_300_000, 50, 5000));
        assertEquals("мало заряда — оценка неточная", 0, Fmt.realCapacity(500_000, 10, 5000));
        assertEquals("датчик врёт", 0, Fmt.realCapacity(50_000, 50, 5000));
        assertEquals("не поддерживается", 0, Fmt.realCapacity(Long.MIN_VALUE, 50, 5000));
    }

    @Test public void hdr() {
        assertEquals("Dolby Vision, HDR10, HDR10+, тип 9", Fmt.hdr(new int[]{1, 2, 4, 9}));
        assertEquals("нет", Fmt.hdr(new int[0]));
    }

    @Test public void vulkan() { assertEquals("1.1.0", Fmt.vulkan(4198400)); }

    @Test public void fileNameIsSafe() {
        assertEquals("phone_info_Xiaomi_12T_Pro_20261224_211500.txt", Fmt.fileName("Xiaomi 12T Pro", "20261224_211500"));
        assertEquals("phone_info_1.txt", Fmt.fileName("Телефон", "1"));
    }

    @Test public void personalNumbersMasked() {
        assertEquals("[ro.ril.oem.imei]: [скрыто]", Fmt.maskProp("[ro.ril.oem.imei]: [861234567890123]"));
        assertEquals("[ro.serialno]: [скрыто]", Fmt.maskProp("[ro.serialno]: [abc]"));
        assertEquals("[ro.serialno]: []", Fmt.maskProp("[ro.serialno]: []"));
        assertEquals("[ro.product.model]: [22081212UG]", Fmt.maskProp("[ro.product.model]: [22081212UG]"));
    }
}
