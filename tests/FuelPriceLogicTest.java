package de.ronny.pololauncher;

public class FuelPriceLogicTest {
    static int fails;
    static void check(boolean ok, String what) { if (!ok) { fails++; System.out.println("FAIL: " + what); } }
    public static void main(String[] a) {
        check(FuelPriceLogic.matches(0, "TS am Marktkauf", "", "Oschatz"), "marktkauf name");
        check(FuelPriceLogic.matches(0, "Tankstelle", "Marktkauf", "OSCHATZ"), "marktkauf brand");
        check(!FuelPriceLogic.matches(0, "TS am Marktkauf", "", "Wurzen"), "marktkauf other town");
        check(!FuelPriceLogic.matches(0, "ARAL", "ARAL", "Oschatz"), "aral not marktkauf");
        check(FuelPriceLogic.matches(1, "HEM Tankstelle", "HEM", "Dahlen"), "hem");
        check(FuelPriceLogic.matches(1, "HEM", "HEM", "Dahlen"), "hem plain");
        check(!FuelPriceLogic.matches(1, "Schlehmann Tank", "", "Dahlen"), "hem substring only");
        check(!FuelPriceLogic.matches(1, "HEM", "HEM", "Oschatz"), "hem wrong town");
        check(FuelPriceLogic.price(1.659d).equals("1,65 €"), "format " + FuelPriceLogic.price(1.659d));
        check(FuelPriceLogic.price(2.199d).equals("2,19 €"), "cut 2.199");
        check(FuelPriceLogic.price(1.700d).equals("1,70 €"), "exact 1.70");
        check(FuelPriceLogic.price(Double.NaN).equals("--"), "nan");
        check(FuelPriceLogic.price(0d).equals("--"), "zero");
        check(FuelPriceLogic.cheaper(1.659d, 1.699d) == 0, "a cheaper");
        check(FuelPriceLogic.cheaper(1.759d, 1.699d) == 1, "b cheaper");
        check(FuelPriceLogic.cheaper(1.699d, 1.699d) == -1, "equal");
        check(FuelPriceLogic.cheaper(Double.NaN, 1.699d) == -1, "nan");
        check(FuelPriceLogic.noPriceText(true, 5L, "").equals("geschlossen"), "fetched without price is closed");
        check(FuelPriceLogic.noPriceText(true, 0L, "").equals("--"), "never fetched stays dashes");
        check(FuelPriceLogic.noPriceText(false, 0L, "offline").equals("offline"), "no station shows note");
        check(FuelPriceLogic.noPriceText(false, 0L, "").equals("--") && FuelPriceLogic.noPriceText(false, 0L, null).equals("--"), "no station no note");
        check(!FuelPriceLogic.hasPrice(Double.NaN) && !FuelPriceLogic.hasPrice(0d) && FuelPriceLogic.hasPrice(1.74d), "hasPrice");
        check(FuelPriceLogic.ALL_NAMES.length == 5 && FuelPriceLogic.ALL_PLACES.length == 5
                && FuelPriceLogic.ALL_SHORT.length == 5 && FuelPriceLogic.FIXED_IDS.length == 5, "five stations");
        check(FuelPriceLogic.FIXED_IDS[2].startsWith("e1cd3d90") && FuelPriceLogic.FIXED_IDS[3].startsWith("62c5b3e1")
                && FuelPriceLogic.FIXED_IDS[4].startsWith("aa370740"), "fixed ids");
        System.out.println(fails == 0 ? "FuelPriceLogicTest OK" : "FuelPriceLogicTest FAILED");
        if (fails != 0) System.exit(1);
    }
}
