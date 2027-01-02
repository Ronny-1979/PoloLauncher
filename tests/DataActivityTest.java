package de.ronny.pololauncher;

public class DataActivityTest {
    static int fails;
    static void check(boolean ok, String name) { if (!ok) { fails++; System.out.println("FAIL: " + name); } }

    public static void main(String[] args) {
        DataActivity a = new DataActivity();
        a.update(1_000, 500);
        check(!a.receiving() && !a.sending() && a.supported(), "first reading only sets the start value");
        a.update(1_100, 520);
        check(!a.receiving() && !a.sending(), "tiny traffic below the threshold stays dark");
        a.update(50_000, 520);
        check(a.receiving() && !a.sending(), "received data lights only the receive arrow");
        a.update(50_000, 9_000);
        check(a.receiving() && a.sending(), "sent data lights the send arrow, receive arrow held one more step");
        a.update(50_000, 9_000);
        check(!a.receiving() && a.sending(), "receive arrow goes out after the hold");
        a.update(50_000, 9_000);
        check(!a.receiving() && !a.sending(), "all dark when idle");
        a.update(10, 10);
        check(!a.receiving() && !a.sending(), "a counter that goes backwards is not traffic");
        a.update(-1, -1);
        check(!a.supported() && !a.receiving() && !a.sending(), "unsupported counters keep the arrows dark");
        a.update(5_000, 5_000);
        a.update(9_000, 9_000);
        check(a.supported() && a.receiving() && a.sending(), "works again when counters come back");
        a.update(0, 0);
        a.update(50_000, 50_000);
        a.reset();
        check(!a.receiving() && !a.sending(), "reset clears the arrows");
        a.update(900_000, 900_000);
        check(!a.receiving() && !a.sending(), "after reset the first reading is only the start value");
        System.out.println(fails == 0 ? "DataActivityTest OK" : "DataActivityTest FAILED");
        if (fails != 0) System.exit(1);
    }
}
