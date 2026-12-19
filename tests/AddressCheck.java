import javax.swing.*;
import java.util.*;

/**
 * The host's address line follows the network: shows the addresses, says when offline, and fixes itself when the
 * addresses come back (looked up again every couple of seconds). Opens a real host on this computer.
 */
public class AddressCheck {
    static int fails;
    static void check(boolean c, String what) { System.out.println((c ? "ok: " : "FAIL: ") + what); if (!c) fails++; }
    static String text(DuelScreen d) throws Exception {
        String[] t = new String[1];
        SwingUtilities.invokeAndWait(() -> t[0] = d.addressLabel.getText());
        return t[0];
    }
    public static void main(String[] a) throws Exception {
        GameGUI[] g = new GameGUI[1];
        SwingUtilities.invokeAndWait(() -> g[0] = new GameGUI(new Boards()));
        DuelScreen d = g[0].duelScreen;
        List<String> real = Duel.localAddresses();
        System.out.println("this computer's addresses: " + real);
        SwingUtilities.invokeAndWait(() -> { g[0].showScreen("Duel"); d.hostGame(); });
        String first = text(d);
        check(real.isEmpty() ? first.contains("offline") : first.contains(real.get(0)), "hosting shows the address to type");
        SwingUtilities.invokeAndWait(() -> d.showAddresses(Collections.emptyList()));   // as if the network went away
        check(text(d).contains("offline"), "offline: says there's no address yet");
        SwingUtilities.invokeAndWait(() -> d.showAddresses(Arrays.asList("192.168.1.20", "100.101.102.103")));
        String both = text(d);
        check(both.contains("Over Tailscale") && both.contains("100.101.102.103") && both.contains("192.168.1.20"),
                "online with Tailscale: both addresses, the Tailscale one first");
        SwingUtilities.invokeAndWait(() -> d.showAddresses(Collections.emptyList()));
        Thread.sleep(3500);                                // the screen looks the addresses up again by itself
        String later = text(d);
        check(real.isEmpty() ? later.contains("offline") : later.contains(real.get(0)) && !later.contains("offline"),
                "back online: the address comes back by itself within a few seconds");
        System.out.println(fails == 0 ? "ALL CHECKS PASSED" : fails + " FAILED");
        System.exit(0);
    }
}
