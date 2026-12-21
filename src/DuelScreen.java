import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.io.IOException;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Puzzle Duel screens: start (host or join), lobby (agree on settings) and the match itself.
 * The rules and networking live in Duel; this class only shows the State and sends what the player does.
 *
 * On the hosting device the Match runs here, and every change is sent to the guest. The guest's actions travel
 * to the host, which checks them, so both screens always show the same game.
 */
public class DuelScreen extends JPanel {
    static final Color BG = GameGUI.BG;
    static final Color ACCENT = GameGUI.ACCENT;
    static final Color MUTED = new Color(110, 110, 110);
    static final Color GOOD = new Color(28, 135, 68);
    static final Color BAD = new Color(190, 48, 43);

    final GameGUI gui;
    final Boards boards;
    private final CardLayout cards = new CardLayout();
    private final JPanel cardPanel = new JPanel(cards);

    // ---- who we are ----
    private enum Role {NONE, HOST, GUEST}

    private Role role = Role.NONE;
    /** 0 on the hosting device, 1 on the joining device. */
    int me;

    // ---- host side ----
    Duel.Match match;
    private Duel.Server server;
    private Duel.DiscoveryResponder responder;
    private Duel.Connection guestConn;
    private long lastBroadcast;
    /**
     * Test mode: the guest seat is taken by a robot on this device that plays a best move, picked like a person would
     * (Humanlike; with "Computer plays like a person" off, any best move).
     */
    private boolean robot;
    static final String ROBOT_NAME = "Robot";
    static final long ROBOT_THINK_MS = 700;           // a short pause so you can see each robot move land
    private String robotTurnKey = "";
    private long robotMoveAt;

    // ---- guest side ----
    private Duel.Connection hostConn;

    // ---- latest state and when it arrived (so clocks can keep counting between updates) ----
    Duel.State st;
    private long stAt;
    private boolean updating;
    private long shownBoard = -2;
    private int shownSize = 0;

    // ---- start card ----
    final JTextField nameField = new JTextField(14);
    final DefaultListModel<Duel.Found> foundModel = new DefaultListModel<>();
    final JList<Duel.Found> foundList = new JList<>(foundModel);
    final JTextField addressField = new JTextField(16);
    final JLabel startStatus = wrapping(GameGUI.BODY_FONT, 470);
    private final JButton refreshButton = GameGUI.button("Look again", this::refreshFound);

    // ---- lobby card ----
    final JLabel playersLabel = wrapping(GameGUI.BIG_FONT, 500);
    /** Says who saves the duel on their computer (DuelLog), so both players know. */
    final JLabel savingLabel = wrapping(GameGUI.SMALL_FONT, 500);
    /** Saves duels between people on this computer, if it has a duel-logs folder (else null). */
    final DuelLog duelLog = DuelLog.create();
    final JLabel addressLabel = wrapping(GameGUI.SMALL_FONT, 500);
    final JTextField lobbyNameField = new JTextField(14);
    final JSpinner[] baseSpin = {new JSpinner(new SpinnerNumberModel(30, 1, 3600, 5)), new JSpinner(new SpinnerNumberModel(30, 1, 3600, 5))};
    final JSpinner[] incSpin = {new JSpinner(new SpinnerNumberModel(0, 0, 600, 1)), new JSpinner(new SpinnerNumberModel(0, 0, 600, 1))};
    final JComboBox<String> gapBox = new JComboBox<>(Duel.GAP_NAMES);
    final JSpinner gapSpin = new JSpinner(new SpinnerNumberModel(3, 0, Duel.MAX_GAP_SEC, 1));
    final JLabel[] timeLabels = {new JLabel(), new JLabel()};
    final JSpinner[] penSpin = {new JSpinner(new SpinnerNumberModel(0, 0, Duel.MAX_PENALTY, 1)),
            new JSpinner(new SpinnerNumberModel(0, 0, Duel.MAX_PENALTY, 1))};
    final JLabel[] penLabels = {new JLabel(), new JLabel()};
    final JLabel penaltyInfo = wrapping(GameGUI.SMALL_FONT, 500);
    final JTextField listField = new JTextField(20);
    final JLabel listInfo = new JLabel(" ");
    private SyncedField listSync;
    final JButton advancedButton = GameGUI.button("Advanced settings\u2026", this::openAdvanced);
    final JLabel advancedSummary = wrapping(GameGUI.SMALL_FONT, 500);
    final JLabel problemLabel = wrapping(GameGUI.BODY_FONT, 500);
    final JButton defaultsButton = GameGUI.button("My defaults\u2026", this::openDefaults);

    // ---- "My defaults": saved settings on this device (from the start screen or a lobby) ----
    List<DuelDefaults.Preset> presets = new ArrayList<>();
    /** The card the defaults screens were opened from ("start", "lobby" or "advanced"); null while they're closed. */
    String defaultsFrom;
    /** The default editor is open. */
    boolean editingDefault;
    private int editIndex = -1;
    private final Set<String> expandedDefaults = new java.util.HashSet<>();
    private boolean defaultsBuiltForLobby;
    final JPanel defaultsListPanel = new JPanel();
    final JLabel defaultsNote = wrapping(GameGUI.BODY_FONT, 520);
    final JLabel defaultsLobbyTip = wrapping(GameGUI.SMALL_FONT, 520);
    final JButton saveLobbyDefaultButton = GameGUI.button("Save this lobby's settings as a default\u2026", this::newDefaultFromLobby);
    final JButton defaultsBackButton = GameGUI.button("Back", this::closeDefaults);
    // the editor
    final JLabel edTitle = new JLabel();
    final JTextField edName = new JTextField(24);
    final JSpinner edMyBase = new JSpinner(new SpinnerNumberModel(30, 1, 3600, 5)), edMyInc = new JSpinner(new SpinnerNumberModel(0, 0, 600, 1));
    final JSpinner edOppBase = new JSpinner(new SpinnerNumberModel(30, 1, 3600, 5)), edOppInc = new JSpinner(new SpinnerNumberModel(0, 0, 600, 1));
    final JSpinner edMyPen = new JSpinner(new SpinnerNumberModel(0, 0, Duel.MAX_PENALTY, 1)), edOppPen = new JSpinner(new SpinnerNumberModel(0, 0, Duel.MAX_PENALTY, 1));
    final JTextField edList = new JTextField(20), edPoints = new JTextField(20);
    final JComboBox<String> edGap = new JComboBox<>(Duel.GAP_NAMES);
    final JSpinner edGapSec = new JSpinner(new SpinnerNumberModel(3, 0, Duel.MAX_GAP_SEC, 1));
    final JComboBox<String> edEnd = new JComboBox<>(END_NAMES);
    final JComboBox<String> edLook = new JComboBox<>(DuelDefaults.LOOK_TEXT);
    final JSpinner edAtkBonus = new JSpinner(new SpinnerNumberModel(0, 0, Duel.MAX_BONUS_SEC, 5)), edAtkInc = new JSpinner(new SpinnerNumberModel(0, 0, Duel.MAX_BONUS_INC, 1));
    final JSpinner edDefBonus = new JSpinner(new SpinnerNumberModel(0, 0, Duel.MAX_BONUS_SEC, 5)), edDefInc = new JSpinner(new SpinnerNumberModel(0, 0, Duel.MAX_BONUS_INC, 1));
    final JCheckBox edEngine = new JCheckBox("The defender can see the engine");
    final JLabel edProblem = wrapping(GameGUI.BODY_FONT, 520);

    // ---- advanced settings card (same agreement rules; shown instead of the lobby while open) ----
    private boolean showingAdvanced;
    /** How a minigame ends: index = (played to the end ? 2 : 0) + (no move limit ? 1 : 0), as Duel's "endmode". */
    static final String[] END_NAMES = {
            "When the attacker can't force the win in time",
            "When no win can be forced at all (no move limit)",
            "Only on a win, the clock, or running out of moves",
            "Only on a win or the clock (no move limit)"};
    /** Under the "A minigame ends" dropdowns. */
    static final String END_TIP = "<html><div style='width:480px'>\"In time\" = within the puzzle's moves. \"No move limit\": "
            + "solving a 3-move puzzle in 4 moves still scores. \"Only on...\": every puzzle is played out, even from a "
            + "position the attacker can no longer win. With every choice, a player left with no legal move ends the "
            + "minigame, because the game is then a draw and nobody can move.</div></html>";
    final JComboBox<String> endBox = new JComboBox<>(END_NAMES);
    final JCheckBox engineBox = new JCheckBox("The defender can see the engine");
    final JCheckBox playAllBox = new JCheckBox("Play every minigame, even once the match is decided");
    final JCheckBox edPlayAll = new JCheckBox("Play every minigame, even once the match is decided");
    static final String NO_FORCED_TEXT = "Skip puzzles where the attacker has only one first move that doesn't lose at once";
    static final String NO_FORCED_TIP = "<html>A first move \"loses at once\" if the defender can then make three in a row "
            + "straight away.<br>With this on, a puzzle is drawn again when every first move but one does that.</html>";
    final JCheckBox noForcedBox = new JCheckBox(NO_FORCED_TEXT);
    final JCheckBox edNoForced = new JCheckBox(NO_FORCED_TEXT);
    /** Bonus time (s at the start of each puzzle) and increment (s per move) for the attacker [0] and defender [1]. */
    final JSpinner[] bonusSpin = {new JSpinner(new SpinnerNumberModel(0, 0, Duel.MAX_BONUS_SEC, 5)),
            new JSpinner(new SpinnerNumberModel(0, 0, Duel.MAX_BONUS_SEC, 5))};
    final JSpinner[] bonusIncSpin = {new JSpinner(new SpinnerNumberModel(0, 0, Duel.MAX_BONUS_INC, 1)),
            new JSpinner(new SpinnerNumberModel(0, 0, Duel.MAX_BONUS_INC, 1))};
    /** After the other player goes back to the lobby, this player keeps the end-of-match screen until they leave it too. */
    private Duel.State frozenOver, pendingLive;
    private boolean wantLobby;
    /** "Symbols": as drawn, or each player shown with the same symbol all match (display only). */
    final DefaultComboBoxModel<String> lookModel = new DefaultComboBoxModel<>();
    final JComboBox<String> lookBox = new JComboBox<>(lookModel);
    private String lookNames = "";
    final JTextField pointsField = new JTextField(20);
    final JLabel pointsInfo = wrapping(GameGUI.SMALL_FONT, 520);
    private SyncedField pointsSync;
    final JLabel advAgreeStatus = wrapping(GameGUI.BODY_FONT, 520);
    final JLabel advMessage = wrapping(GameGUI.BODY_FONT, 520);
    final JButton agreeButton = GameGUI.button("Agree and start", this::toggleAgree);
    final JLabel agreeStatus = wrapping(GameGUI.BODY_FONT, 500);
    final JLabel lobbyMessage = wrapping(GameGUI.BODY_FONT, 500);

    // ---- play card ----
    GameGUI.BoardPanel boardPanel;
    final JLabel scoreLabel = new JLabel(" ");
    final JLabel minigameLabel = new JLabel(" ");
    final JLabel roleLabel = GameGUI.wrapLabel(GameGUI.BODY_FONT);
    final JLabel movesLeftLabel = new JLabel(" ");
    final JLabel[] clockNames = {new JLabel(), new JLabel()};
    final JLabel[] clockTimes = {new JLabel(), new JLabel()};
    final JPanel[] clockPanels = {new JPanel(new BorderLayout()), new JPanel(new BorderLayout())};
    final JLabel statusLabel = GameGUI.wrapLabel(GameGUI.BOLD_FONT);
    final JPanel enginePanel = new JPanel(new BorderLayout(0, 4));
    final JLabel engineInfo = GameGUI.wrapLabel(GameGUI.SMALL_FONT);
    final DefaultTableModel engineModel = new DefaultTableModel(new Object[]{"Move", "Result"}, 0) {
        @Override
        public boolean isCellEditable(int r, int c) {
            return false;
        }
    };
    final JTable engineTable = new JTable(engineModel);
    private final List<Color> engineColors = new ArrayList<>();
    final JTextArea resultsArea = new JTextArea();
    final JButton rematchButton = GameGUI.button("Back to lobby for a rematch", this::backToLobby);
    final JButton exportMatchButton = GameGUI.button("Export match\u2026", this::exportMatch);
    final JButton nextButton = GameGUI.button("Next puzzle", () -> intent("NEXT"));

    // ---- centre of the play screen: the board (with role badges) or, between puzzles, a result card ----
    private final CardLayout centerCards = new CardLayout();
    private final JPanel centerPanel = new JPanel(centerCards);
    final JLabel myBadge = new JLabel();
    final JLabel oppBadge = new JLabel();
    final JLabel betweenKicker = new JLabel(" ");
    final JLabel betweenTitle = new JLabel(" ");
    final JLabel betweenReason = new JLabel(" ");
    final JLabel betweenScore = new JLabel(" ");
    final JLabel betweenNext = new JLabel();
    final JLabel betweenCountdown = new JLabel(" ");
    final JLabel betweenWait = new JLabel(" ");
    final JButton analyzeButton = GameGUI.button("Review this puzzle", this::analyzeLast);
    final JComboBox<String> analyzePick = new JComboBox<>();
    final JButton analyzePickButton = GameGUI.button("Analyze", this::analyzePicked);
    private final JPanel analyzeOverRow = row();
    private final List<Integer> analyzeIndexes = new ArrayList<>();
    AnalysisSidebar analysis;
    private String shownCenter = "";

    static final Color ATTACK_BG = new Color(255, 231, 210), ATTACK_FG = new Color(186, 84, 18);
    static final Color DEFEND_BG = new Color(220, 233, 251), DEFEND_FG = new Color(36, 88, 170);

    /** The board (4x4 or 5x5) a minigame of this size is played on. */
    GameGUI.View view(int size) {
        return size == 5 && gui.v5 != null ? gui.v5 : gui.v4;
    }

    /** The board of the current minigame. */
    GameGUI.View vw() {
        return view(st == null ? 4 : st.size);
    }

    public DuelScreen(GameGUI gui, Boards boards, JComponent header) {
        super(new BorderLayout());
        this.gui = gui;
        this.boards = boards;
        setBackground(BG);
        add(header, BorderLayout.NORTH);
        cardPanel.setOpaque(false);
        cardPanel.add(buildStart(), "start");
        cardPanel.add(buildLobby(), "lobby");
        cardPanel.add(buildAdvanced(), "advanced");
        cardPanel.add(buildPlay(), "play");
        cardPanel.add(buildDefaults(), "defaults");
        cardPanel.add(buildDefaultEditor(), "defaultEdit");
        add(cardPanel, BorderLayout.CENTER);
        cards.show(cardPanel, "start");

        // 10 times a second: run the host's clocks, keep the guest's clocks moving between updates
        new Timer(100, e -> tick()).start();
    }

    // =====================================================================
    // Building the cards
    // =====================================================================

    private JPanel buildStart() {
        JPanel outer = new JPanel(new GridBagLayout());
        outer.setBackground(BG);
        JPanel box = new JPanel();
        box.setOpaque(false);
        box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
        box.setPreferredSize(new Dimension(560, 710));

        JLabel rules = new JLabel("<html><div style='width:420px'>Two players on two devices take turns attacking and "
                + "defending puzzles. The attacker gets the winning side and must win within the puzzle's number of moves; "
                + "the defender gets the losing side and normally can see the engine. A win as attacker scores points.</div></html>");
        rules.setFont(GameGUI.BODY_FONT);
        add(box, rules);

        JPanel nameRow = row();
        nameRow.add(new JLabel("Your name (you can change it later):"));
        String user = System.getProperty("user.name", "Player");
        nameField.setText(user.isEmpty() ? "Player" : Character.toUpperCase(user.charAt(0)) + user.substring(1));
        nameRow.add(nameField);
        add(box, nameRow);

        add(box, heading("Host a game"));
        JPanel hostRow = row();
        hostRow.add(GameGUI.button("Host a game", this::hostGame));
        JLabel hostTip = new JLabel("The other player then joins you.");
        hostTip.setForeground(MUTED);
        hostRow.add(hostTip);
        add(box, hostRow);

        add(box, heading("Test against a robot"));
        JPanel robotRow = row();
        robotRow.add(GameGUI.button("Play against a robot", this::playRobot));
        JLabel robotTip = new JLabel("For testing: it plays a best move, picked like a person would.");
        robotTip.setForeground(MUTED);
        robotRow.add(robotTip);
        add(box, robotRow);

        add(box, heading("Play over the internet"));
        JPanel netRow = row();
        netRow.add(GameGUI.button("How to play online\u2026", this::showOnlineHelp));
        JLabel netTip = new JLabel("With someone who isn't on your network (uses Tailscale, free).");
        netTip.setForeground(MUTED);
        netRow.add(netTip);
        add(box, netRow);

        add(box, heading("My defaults"));
        JPanel defRow = row();
        defRow.add(GameGUI.button("My defaults\u2026", this::openDefaults));
        JLabel defTip = new JLabel("Saved settings you can load in a lobby with one click.");
        defTip.setForeground(MUTED);
        defRow.add(defTip);
        add(box, defRow);

        add(box, heading("Join a game"));
        JLabel foundTip = new JLabel("Games on your network:");
        foundTip.setForeground(MUTED);
        add(box, foundTip);
        foundList.setVisibleRowCount(4);
        foundList.setFont(GameGUI.BODY_FONT);
        foundList.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() == 2) joinSelected();
            }
        });
        JScrollPane foundScroll = new JScrollPane(foundList);
        foundScroll.setPreferredSize(new Dimension(420, 90));
        foundScroll.setBorder(BorderFactory.createEmptyBorder());
        add(box, foundScroll);
        JPanel foundButtons = row();
        foundButtons.add(GameGUI.button("Join selected game", this::joinSelected));
        foundButtons.add(refreshButton);
        add(box, foundButtons);

        JPanel addrRow = row();
        addrRow.add(new JLabel("Or join by address:"));
        addressField.setToolTipText("The host's address, e.g. 192.168.1.23 (add :port if the host shows one)");
        addressField.addActionListener(e -> joinAddress());
        addrRow.add(addressField);
        addrRow.add(GameGUI.button("Join", this::joinAddress));
        add(box, addrRow);
        add(box, startStatus);
        outer.add(box);
        return outer;
    }

    private JPanel buildLobby() {
        JPanel outer = new JPanel(new GridBagLayout());
        outer.setBackground(BG);
        JPanel box = new JPanel();
        box.setOpaque(false);
        box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
        box.setPreferredSize(new Dimension(600, 650));

        add(box, playersLabel);
        savingLabel.setForeground(MUTED);
        add(box, savingLabel);
        addressLabel.setForeground(MUTED);
        add(box, addressLabel);

        // Your own name: the one thing that doesn't need the other player's agreement
        JPanel nameRow = row();
        nameRow.add(new JLabel("Your name:"));
        lobbyNameField.addActionListener(e -> sendName());
        lobbyNameField.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                sendName();
            }
        });
        nameRow.add(lobbyNameField);
        JLabel nameTip = new JLabel("(no agreement needed)");
        nameTip.setForeground(MUTED);
        nameRow.add(nameTip);
        add(box, nameRow);

        add(box, heading("Settings (both players must agree)"));
        JLabel xoNote = new JLabel("<html><div style='width:430px'>Who plays X and who plays O is drawn at random at the start "
                + "of every minigame (the \"Symbols\" advanced setting can show each player with the same symbol all match). "
                + "When only one side has puzzles that long (11 moves on 4x4), the attacker gets it.</div></html>");
        xoNote.setForeground(MUTED);
        add(box, xoNote);

        for (int p = 0; p < 2; p++) {
            final int player = p;
            JPanel tRow = row();
            timeLabels[p].setPreferredSize(new Dimension(170, 22));
            tRow.add(timeLabels[p]);
            ((JSpinner.DefaultEditor) baseSpin[p].getEditor()).getTextField().setColumns(4);
            ((JSpinner.DefaultEditor) incSpin[p].getEditor()).getTextField().setColumns(3);
            tRow.add(baseSpin[p]);
            tRow.add(new JLabel("seconds  +"));
            tRow.add(incSpin[p]);
            tRow.add(new JLabel("per move"));
            baseSpin[p].addChangeListener(e -> {
                if (!updating) intent("SET", "base" + player, "" + baseSpin[player].getValue());
            });
            incSpin[p].addChangeListener(e -> {
                if (!updating) intent("SET", "inc" + player, "" + incSpin[player].getValue());
            });
            add(box, tRow);
        }

        JPanel listRow = row();
        listRow.add(new JLabel("Puzzle lengths (# = 5x5):"));
        listField.setToolTipText("Moves to win, separated by commas. Put # before a number for a 5x5 puzzle, e.g. 1, 2, #2, #3.");
        listSync = new SyncedField(listField, "list", "list", () -> st.list, Duel::parseList, this::showListInfo);
        listRow.add(listField);
        add(box, listRow);
        listInfo.setFont(GameGUI.SMALL_FONT);
        add(box, listInfo);

        add(box, problemLabel);
        problemLabel.setForeground(BAD);
        JPanel advRow = row();
        advRow.add(advancedButton);
        advRow.add(defaultsButton);
        JLabel advTip = new JLabel("<html><div style='width:480px'>Advanced: penalties, between minigames, points, how "
                + "puzzles end, the engine. My defaults: load your saved settings, or save these.</div></html>");
        advTip.setFont(GameGUI.SMALL_FONT);
        advTip.setForeground(MUTED);
        add(box, Box.createVerticalStrut(4));
        add(box, advRow);
        add(box, advTip);
        add(box, advancedSummary);
        advancedSummary.setForeground(MUTED);

        JPanel agreeRow = row();
        agreeButton.setFont(GameGUI.BOLD_FONT);
        agreeRow.add(agreeButton);
        agreeRow.add(GameGUI.button("Leave", this::leave));
        add(box, Box.createVerticalStrut(6));
        add(box, agreeRow);
        add(box, agreeStatus);
        lobbyMessage.setForeground(MUTED);
        add(box, lobbyMessage);
        outer.add(box);
        return outer;
    }

    /** The less common settings. They work exactly like the lobby's: both players must agree to them. */
    private JPanel buildAdvanced() {
        JPanel outer = new JPanel(new GridBagLayout());
        outer.setBackground(BG);
        JPanel box = new JPanel();
        box.setOpaque(false);
        box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
        box.setPreferredSize(new Dimension(640, 830));

        add(box, heading("Advanced settings (both players must agree)"));

        // Optional handicap: extra moves on every puzzle a player attacks (both players must agree)
        for (int p = 0; p < 2; p++) {
            final int player = p;
            JPanel pRow = row();
            penLabels[p].setPreferredSize(new Dimension(170, 22));
            pRow.add(penLabels[p]);
            pRow.add(new JLabel("+"));
            ((JSpinner.DefaultEditor) penSpin[p].getEditor()).getTextField().setColumns(3);
            pRow.add(penSpin[p]);
            pRow.add(new JLabel("moves on every puzzle they attack"));
            penSpin[p].addChangeListener(e -> {
                if (!updating) intent("SET", "pen" + player, "" + penSpin[player].getValue());
            });
            add(box, pRow);
        }

        penaltyInfo.setForeground(MUTED);
        add(box, penaltyInfo);

        // What happens between minigames (agreed): timer only, or one / both players press Next, then the timer
        JPanel gapRow = row();
        gapRow.add(new JLabel("Between minigames:"));
        gapRow.add(gapBox);
        gapRow.add(new JLabel("then"));
        ((JSpinner.DefaultEditor) gapSpin.getEditor()).getTextField().setColumns(3);
        gapRow.add(gapSpin);
        gapRow.add(new JLabel("s timer"));
        gapBox.addActionListener(e -> {
            if (!updating && gapBox.getSelectedIndex() >= 0) intent("SET", "gapmode", "" + gapBox.getSelectedIndex());
        });
        gapSpin.addChangeListener(e -> {
            if (!updating) intent("SET", "gapsec", "" + gapSpin.getValue());
        });
        add(box, gapRow);


        // When a minigame ends
        JPanel endRow = row();
        endRow.add(new JLabel("A minigame ends:"));
        endRow.add(endBox);
        endBox.addActionListener(e -> {
            if (!updating && endBox.getSelectedIndex() >= 0) intent("SET", "endmode", "" + endBox.getSelectedIndex());
        });
        add(box, endRow);
        JLabel endTip = new JLabel(END_TIP);
        endTip.setFont(GameGUI.SMALL_FONT);
        endTip.setForeground(MUTED);
        add(box, endTip);

        // Points per entry of the length list
        JPanel pointsRow = row();
        pointsRow.add(new JLabel("Points for each puzzle length in the list:"));
        pointsField.setToolTipText("One number per entry of the length list, separated by commas. Empty = 1 point each.");
        pointsSync = new SyncedField(pointsField, "points", "points list", () -> st.points, t -> Duel.parsePoints(t, -1),
                this::showPointsInfo);
        pointsRow.add(pointsField);
        add(box, pointsRow);
        add(box, pointsInfo);

        // Symbols: purely visual. Fixing them swaps X and O on screen in the minigames where a player drew the other one
        JPanel lookRow = row();
        lookRow.add(new JLabel("Symbols:"));
        lookRow.add(lookBox);
        lookBox.addActionListener(e -> {
            if (!updating && lookBox.getSelectedIndex() >= 0) intent("SET", "look", "" + lookBox.getSelectedIndex());
        });
        add(box, lookRow);
        JLabel lookTip = new JLabel("<html><div style='width:500px'>Display only: X and O are still drawn at random, but with a "
                + "fixed choice each player always looks like the same symbol (pieces, colours and text are swapped "
                + "on both screens when needed).</div></html>");
        lookTip.setFont(GameGUI.SMALL_FONT);
        lookTip.setForeground(MUTED);
        add(box, lookTip);

        // Bonus time and increment by role, on top of each player's own time
        String[] roles = {"Attacker", "Defender"}, keys = {"atk", "def"};
        for (int k = 0; k < 2; k++) {
            final String key = keys[k];
            final int kk = k;
            JPanel bRow = row();
            JLabel l = new JLabel(roles[k] + " bonus:");
            l.setPreferredSize(new Dimension(110, 22));
            bRow.add(l);
            bRow.add(new JLabel("+"));
            ((JSpinner.DefaultEditor) bonusSpin[k].getEditor()).getTextField().setColumns(3);
            ((JSpinner.DefaultEditor) bonusIncSpin[k].getEditor()).getTextField().setColumns(3);
            bRow.add(bonusSpin[k]);
            bRow.add(new JLabel("seconds per puzzle  +"));
            bRow.add(bonusIncSpin[k]);
            bRow.add(new JLabel("per move"));
            bonusSpin[k].addChangeListener(e -> {
                if (!updating) intent("SET", key + "bonus", "" + bonusSpin[kk].getValue());
            });
            bonusIncSpin[k].addChangeListener(e -> {
                if (!updating) intent("SET", key + "inc", "" + bonusIncSpin[kk].getValue());
            });
            add(box, bRow);
        }

        engineBox.setOpaque(false);
        engineBox.addActionListener(e -> {
            if (!updating) intent("SET", "engine", engineBox.isSelected() ? "1" : "0");
        });
        add(box, engineBox);
        playAllBox.setOpaque(false);
        playAllBox.setToolTipText("Normally the match ends as soon as the player behind can no longer catch up.");
        playAllBox.addActionListener(e -> {
            if (!updating) intent("SET", "playall", playAllBox.isSelected() ? "1" : "0");
        });
        add(box, playAllBox);
        noForcedBox.setOpaque(false);
        noForcedBox.setToolTipText(NO_FORCED_TIP);
        noForcedBox.addActionListener(e -> {
            if (!updating) intent("SET", "noforced", noForcedBox.isSelected() ? "1" : "0");
        });
        add(box, noForcedBox);

        JPanel backRow = row();
        backRow.add(GameGUI.button("Back to the main settings", this::closeAdvanced));
        add(box, Box.createVerticalStrut(8));
        add(box, backRow);
        add(box, advAgreeStatus);
        advMessage.setForeground(MUTED);
        add(box, advMessage);
        outer.add(box);
        return outer;
    }

    void openAdvanced() {
        showingAdvanced = true;
        if (st != null && Duel.LOBBY.equals(st.phase)) cards.show(cardPanel, "advanced");
    }

    void closeAdvanced() {
        showingAdvanced = false;
        if (st != null && Duel.LOBBY.equals(st.phase)) cards.show(cardPanel, "lobby");
    }

    private JPanel buildPlay() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBackground(BG);
        boardPanel = gui.new BoardPanel();
        boardPanel.setBorder(new EmptyBorder(10, 10, 10, 10));
        boardPanel.setController(new GameGUI.BoardController() {
            @Override
            public boolean canPick(int square) {
                if (st == null || !Duel.PLAY.equals(st.phase) || st.board < 0) return false;
                int mySymbol = st.symbolOf(me);
                return vw().r.turn(st.board) == mySymbol && vw().ownerOf(st.board, square) == mySymbol;
            }

            @Override
            public Set<Integer> targets(int square) {
                return vw().legalTargets(st.board, square);
            }

            @Override
            public void moved(int from, int to) {
                intent("MOVE", "" + from, "" + to);
            }
        });
        // Board card: who is X/O and who attacks/defends, right above the board
        JPanel boardCard = new JPanel(new BorderLayout());
        boardCard.setOpaque(false);
        JPanel badges = new JPanel(new GridLayout(1, 2, 10, 0));
        badges.setOpaque(false);
        badges.setBorder(new EmptyBorder(10, 10, 0, 10));
        for (JLabel b : new JLabel[]{myBadge, oppBadge}) {
            b.setOpaque(true);
            b.setBorder(new EmptyBorder(8, 12, 8, 12));
            b.setIconTextGap(12);
            badges.add(b);
        }
        boardCard.add(badges, BorderLayout.NORTH);
        boardCard.add(boardPanel, BorderLayout.CENTER);
        centerPanel.setOpaque(false);
        centerPanel.add(boardCard, "board");
        centerPanel.add(buildBetween(), "between");
        panel.add(centerPanel, BorderLayout.CENTER);

        analysis = new AnalysisSidebar();
        analysis.setVisible(false);
        panel.add(analysis, BorderLayout.WEST);

        JPanel side = new JPanel();
        side.setOpaque(false);
        side.setLayout(new BoxLayout(side, BoxLayout.Y_AXIS));
        side.setBorder(new EmptyBorder(12, 6, 12, 16));
        side.setPreferredSize(new Dimension(390, 10));

        scoreLabel.setFont(new Font("SansSerif", Font.BOLD, 20));
        scoreLabel.setForeground(ACCENT);
        add(side, scoreLabel);
        minigameLabel.setFont(GameGUI.BODY_FONT);
        add(side, minigameLabel);
        add(side, roleLabel);

        movesLeftLabel.setFont(new Font("SansSerif", Font.BOLD, 26));
        add(side, movesLeftLabel);

        JPanel clocks = new JPanel(new GridLayout(1, 2, 8, 0));
        clocks.setOpaque(false);
        for (int p = 0; p < 2; p++) {
            clockNames[p].setFont(GameGUI.BODY_FONT);
            clockTimes[p].setFont(new Font("Monospaced", Font.BOLD, 28));
            clockPanels[p].setBorder(new EmptyBorder(6, 10, 6, 10));
            clockPanels[p].add(clockNames[p], BorderLayout.NORTH);
            clockPanels[p].add(clockTimes[p], BorderLayout.CENTER);
            clocks.add(clockPanels[p]);
        }
        add(side, clocks);
        add(side, statusLabel);

        // The defender's engine: every move for the side to move, scored with perfect play
        enginePanel.setOpaque(false);
        JLabel engineHeading = heading("Engine (only you can see this)");
        enginePanel.add(engineHeading, BorderLayout.NORTH);
        engineTable.setFont(GameGUI.BODY_FONT);
        engineTable.setRowHeight(21);
        engineTable.setTableHeader(null);
        engineTable.setShowGrid(false);
        engineTable.setIntercellSpacing(new Dimension(0, 0));
        engineTable.setFocusable(false);
        engineTable.setRowSelectionAllowed(false);
        engineTable.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean focus, int row, int col) {
                Component c = super.getTableCellRendererComponent(t, v, false, false, row, col);
                c.setForeground(col == 1 && row < engineColors.size() ? engineColors.get(row) : Color.DARK_GRAY);
                setFont(col == 1 ? GameGUI.BOLD_FONT : GameGUI.BODY_FONT);
                return c;
            }
        });
        JScrollPane engineScroll = new JScrollPane(engineTable);
        engineScroll.setBorder(BorderFactory.createEmptyBorder());
        engineScroll.getViewport().setBackground(Color.WHITE);
        engineScroll.setPreferredSize(new Dimension(300, 140));
        JPanel engineBody = new JPanel(new BorderLayout(0, 4));
        engineBody.setOpaque(false);
        engineBody.add(engineInfo, BorderLayout.NORTH);
        engineBody.add(engineScroll, BorderLayout.CENTER);
        enginePanel.add(engineBody, BorderLayout.CENTER);
        enginePanel.setAlignmentX(LEFT_ALIGNMENT);
        enginePanel.setMaximumSize(new Dimension(Integer.MAX_VALUE, 230));
        side.add(enginePanel);
        side.add(Box.createVerticalStrut(8));

        resultsArea.setEditable(false);
        resultsArea.setFont(GameGUI.SMALL_FONT);
        resultsArea.setLineWrap(true);
        resultsArea.setWrapStyleWord(true);
        resultsArea.setMargin(new Insets(6, 8, 6, 8));
        JScrollPane resultsScroll = new JScrollPane(resultsArea);
        resultsScroll.setBorder(BorderFactory.createEmptyBorder());
        resultsScroll.setPreferredSize(new Dimension(300, 120));
        JPanel resultsSection = GameGUI.section("Results", resultsScroll);
        resultsSection.setAlignmentX(LEFT_ALIGNMENT);
        side.add(resultsSection);
        side.add(Box.createVerticalStrut(8));

        JPanel buttons = row();
        buttons.add(GameGUI.button("Leave", this::leave));
        add(side, buttons);
        panel.add(side, BorderLayout.EAST);
        return panel;
    }

    /** Shown instead of the board between puzzles (and at the end): the result, big, and what comes next. */
    private JPanel buildBetween() {
        JPanel outer = new JPanel(new GridBagLayout());
        outer.setBackground(new Color(250, 248, 243));
        JPanel box = new JPanel();
        box.setOpaque(false);
        box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
        betweenKicker.setFont(new Font("SansSerif", Font.BOLD, 15));
        betweenKicker.setForeground(MUTED);
        betweenTitle.setFont(new Font("SansSerif", Font.BOLD, 34));
        betweenReason.setFont(new Font("SansSerif", Font.PLAIN, 16));
        betweenReason.setForeground(Color.DARK_GRAY);
        betweenScore.setFont(new Font("SansSerif", Font.BOLD, 22));
        betweenScore.setForeground(ACCENT);
        betweenNext.setFont(GameGUI.BODY_FONT);
        betweenNext.setOpaque(true);
        betweenNext.setBorder(new EmptyBorder(10, 14, 10, 14));
        betweenNext.setIconTextGap(14);
        betweenCountdown.setFont(new Font("SansSerif", Font.BOLD, 40));
        betweenCountdown.setForeground(ACCENT);
        betweenWait.setFont(GameGUI.BODY_FONT);
        betweenWait.setForeground(Color.DARK_GRAY);
        nextButton.setFont(new Font("SansSerif", Font.BOLD, 18));
        rematchButton.setFont(GameGUI.BOLD_FONT);
        analyzeOverRow.add(new JLabel("Review a puzzle:"));
        analyzeOverRow.add(analyzePick);
        analyzeOverRow.add(analyzePickButton);
        for (JComponent c : new JComponent[]{betweenKicker, betweenTitle, betweenReason, betweenScore, betweenNext,
                betweenCountdown, betweenWait, nextButton, rematchButton, exportMatchButton, analyzeButton, analyzeOverRow}) {
            c.setAlignmentX(CENTER_ALIGNMENT);
            box.add(c);
            box.add(Box.createVerticalStrut(c == betweenTitle || c == betweenScore ? 14 : 8));
        }
        outer.add(box);
        return outer;
    }

    /**
     * A label for messages on the start, lobby and settings screens: plain text set on it wraps at this width instead
     * of being cut off with "...". Text that is already HTML is used as it is.
     */
    static JLabel wrapping(Font font, int width) {
        JLabel l = new JLabel(" ") {
            @Override
            public void setText(String text) {
                if (text != null && !text.trim().isEmpty() && !text.startsWith("<html>")) {
                    text = "<html><div style='width:" + width + "px'>" + text.replace("&", "&amp;").replace("<", "&lt;")
                            .replace(">", "&gt;").replace("\n", "<br>") + "</div></html>";
                }
                super.setText(text);
            }
        };
        l.setFont(font);
        return l;
    }

    private static JPanel row() {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        p.setOpaque(false);
        return p;
    }

    private static JLabel heading(String text) {
        JLabel l = new JLabel(text);
        l.setFont(GameGUI.BOLD_FONT);
        l.setForeground(ACCENT);
        l.setBorder(new EmptyBorder(12, 0, 2, 0));
        return l;
    }

    private static void add(JPanel box, JComponent c) {
        c.setAlignmentX(LEFT_ALIGNMENT);
        if (!(c instanceof JLabel) && !(c instanceof JScrollPane)) {
            c.setMaximumSize(new Dimension(Integer.MAX_VALUE, c.getPreferredSize().height));
        }
        box.add(c);
        box.add(Box.createVerticalStrut(4));
    }

    private static void add(JPanel box, Component c) {
        box.add(c);
    }

    /** Step-by-step instructions for playing over the internet with Tailscale. */
    static final String ONLINE_HELP = "<html><body style='font-family:sans-serif; font-size:12pt'>"
            + "<h2 style='margin-top:0'>Play over the internet with Tailscale</h2>"
            + "<p>Tailscale is a free app that links your two computers as if they were on the same network. "
            + "<b>Both players</b> need it. It's free for personal use.</p>"
            + "<h3>Once: install it (both players)</h3><ol>"
            + "<li>Download Tailscale from <a href='https://tailscale.com/download'>tailscale.com/download</a> and "
            + "install it (on a Mac: the Mac App Store version is fine).</li>"
            + "<li>Open it and sign in. A Google, Microsoft, Apple or GitHub account works; each player uses their own.</li>"
            + "<li>Make sure it says <i>Connected</i> (on a Mac, the Tailscale icon in the menu bar).</li></ol>"
            + "<h3>Once: link your two computers</h3><ol start='4'>"
            + "<li>The player who will <b>host</b> opens <a href='https://login.tailscale.com/admin/machines'>"
            + "login.tailscale.com/admin/machines</a>, opens the <b>\u2026</b> menu next to their computer, chooses "
            + "<b>Share</b>, then <b>Copy invite link</b>, and sends that link to the other player.</li>"
            + "<li>The other player opens the link and accepts. (To host the other way round too, they share their "
            + "computer the same way.)</li></ol>"
            + "<h3>Every time you play</h3><ol start='6'>"
            + "<li>Both players: make sure Tailscale is connected.</li>"
            + "<li>The host presses <b>Host a game</b>. The lobby shows the address to give the other player "
            + "(<i>Over Tailscale: ...</i>, starting with 100.).</li>"
            + "<li>The other player types that address in <b>Or join by address</b> and presses <b>Join</b>.</li></ol>"
            + "<h3>If it doesn't connect</h3><ul>"
            + "<li>Games over Tailscale don't appear in \"Games on your network\": type the address.</li>"
            + "<li>On a Mac, if the host is asked whether to allow incoming connections for Java, click <b>Allow</b>.</li>"
            + "<li>Check that both players show as connected in the Tailscale app, and that the invite was accepted.</li>"
            + "<li>Both players need the same version of this game.</li></ul>"
            + "</body></html>";

    void showOnlineHelp() {
        JEditorPane text = new JEditorPane("text/html", ONLINE_HELP);
        text.setEditable(false);
        text.setBackground(Color.WHITE);
        text.setBorder(new EmptyBorder(12, 14, 12, 14));
        text.addHyperlinkListener(e -> {
            if (e.getEventType() != javax.swing.event.HyperlinkEvent.EventType.ACTIVATED || e.getURL() == null) return;
            try {
                Desktop.getDesktop().browse(e.getURL().toURI());
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "Open this address in your browser:\n" + e.getURL(), "Link",
                        JOptionPane.INFORMATION_MESSAGE);
            }
        });
        JScrollPane scroll = new JScrollPane(text, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setPreferredSize(new Dimension(620, 560));
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        SwingUtilities.invokeLater(() -> scroll.getVerticalScrollBar().setValue(0));
        JOptionPane.showMessageDialog(this, scroll, "How to play online", JOptionPane.PLAIN_MESSAGE);
    }

    // =====================================================================
    // My defaults: the player's own saved settings, on this device
    // =====================================================================

    /** In a lobby right now (so a default can be used). */
    boolean inLobby() {
        return role != Role.NONE && st != null && Duel.LOBBY.equals(st.phase);
    }

    private JPanel buildDefaults() {
        JPanel outer = new JPanel(new GridBagLayout());
        outer.setBackground(BG);
        JPanel box = new JPanel();
        box.setOpaque(false);
        box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
        box.setPreferredSize(new Dimension(640, 700));

        add(box, heading("My defaults"));
        JLabel tip = new JLabel("<html><div style='width:490px'>Settings you save here stay on this device. \"You\" is you and "
                + "\"opponent\" is whoever you play, whether you host or join.</div></html>");
        tip.setFont(GameGUI.BODY_FONT);
        tip.setForeground(MUTED);
        add(box, tip);
        defaultsLobbyTip.setForeground(MUTED);
        add(box, defaultsLobbyTip);

        JPanel buttons = row();
        buttons.add(GameGUI.button("New default\u2026", this::newDefault));
        buttons.add(saveLobbyDefaultButton);
        buttons.add(defaultsBackButton);
        add(box, buttons);
        defaultsNote.setForeground(MUTED);
        add(box, defaultsNote);

        defaultsListPanel.setLayout(new BoxLayout(defaultsListPanel, BoxLayout.Y_AXIS));
        defaultsListPanel.setOpaque(false);
        JPanel holder = new TrackWidthPanel();            // keeps the boxes at the top, as wide as the view
        holder.setOpaque(false);
        holder.add(defaultsListPanel, BorderLayout.NORTH);
        JScrollPane scroll = new JScrollPane(holder, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getViewport().setBackground(BG);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        scroll.setPreferredSize(new Dimension(620, 520));
        scroll.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
        scroll.setAlignmentX(LEFT_ALIGNMENT);
        box.add(scroll);
        outer.add(box);
        return outer;
    }

    /** A panel that a scroll pane keeps as wide as its view (so only vertical scrolling). */
    static class TrackWidthPanel extends JPanel implements Scrollable {
        TrackWidthPanel() {
            super(new BorderLayout());
        }

        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        public int getScrollableUnitIncrement(Rectangle r, int o, int d) {
            return 16;
        }

        public int getScrollableBlockIncrement(Rectangle r, int o, int d) {
            return Math.max(16, r.height - 32);
        }

        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }

    /** One default: its name big and bold in a box, a button to list its settings, and Edit / Delete (/ Use). */
    private JPanel defaultBox(int index) {
        DuelDefaults.Preset p = presets.get(index);
        JPanel card = new JPanel();
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBackground(Color.WHITE);
        card.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(new Color(200, 200, 200), 1),
                new EmptyBorder(10, 14, 10, 14)));
        card.setAlignmentX(LEFT_ALIGNMENT);

        JLabel name = new JLabel(p.name);
        name.setFont(new Font("SansSerif", Font.BOLD, 26));
        name.setAlignmentX(LEFT_ALIGNMENT);
        card.add(name);
        card.add(Box.createVerticalStrut(6));

        boolean open = expandedDefaults.contains(p.name);
        JLabel details = new JLabel(detailsHtml(p));
        details.setFont(GameGUI.BODY_FONT);
        details.setAlignmentX(LEFT_ALIGNMENT);
        details.setVisible(open);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        buttons.setOpaque(false);
        buttons.setAlignmentX(LEFT_ALIGNMENT);
        if (inLobby()) {
            JButton use = GameGUI.button("Use in this lobby", () -> useDefault(index));
            use.setFont(GameGUI.BOLD_FONT);
            buttons.add(use);
        }
        JButton show = new JButton(open ? "Hide settings" : "Show all settings");
        show.setFocusPainted(false);
        show.addActionListener(e -> {
            boolean now = !details.isVisible();
            details.setVisible(now);
            show.setText(now ? "Hide settings" : "Show all settings");
            if (now) expandedDefaults.add(p.name);
            else expandedDefaults.remove(p.name);
            defaultsListPanel.revalidate();
            defaultsListPanel.repaint();
        });
        buttons.add(show);
        buttons.add(GameGUI.button("Edit\u2026", () -> editDefault(index)));
        buttons.add(GameGUI.button("Delete", () -> deleteDefault(index, true)));
        card.add(buttons);
        card.add(Box.createVerticalStrut(4));
        card.add(details);
        card.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
        return card;
    }

    static String detailsHtml(DuelDefaults.Preset p) {
        StringBuilder sb = new StringBuilder("<html><div style='width:470px'><ul style='margin-left:16px'>");
        for (String line : p.describe()) {
            sb.append("<li>").append(line.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")).append("</li>");
        }
        return sb.append("</ul></div></html>").toString();
    }

    void rebuildDefaults() {
        defaultsBuiltForLobby = inLobby();
        defaultsListPanel.removeAll();
        if (presets.isEmpty()) {
            JLabel none = new JLabel("No defaults yet. Press \"New default\" to make one.");
            none.setForeground(MUTED);
            none.setAlignmentX(LEFT_ALIGNMENT);
            defaultsListPanel.add(none);
        }
        for (int i = 0; i < presets.size(); i++) {
            defaultsListPanel.add(defaultBox(i));
            defaultsListPanel.add(Box.createVerticalStrut(10));
        }
        saveLobbyDefaultButton.setVisible(inLobby());
        defaultsLobbyTip.setText(inLobby()
                ? "Using a default changes this lobby's settings to it, and both players have to agree again."
                : "To use a default, open this screen from a lobby (the \"My defaults\" button next to Advanced settings).");
        defaultsBackButton.setText(inLobby() ? "Back to the lobby" : "Back");
        defaultsListPanel.revalidate();
        defaultsListPanel.repaint();
    }

    void openDefaults() {
        if (defaultsFrom == null) {
            defaultsFrom = inLobby() ? (showingAdvanced ? "advanced" : "lobby") : "start";
        }
        editingDefault = false;
        presets = DuelDefaults.load();
        defaultsNote.setText(" ");
        rebuildDefaults();
        cards.show(cardPanel, "defaults");
    }

    void closeDefaults() {
        defaultsFrom = null;
        editingDefault = false;
        if (inLobby()) cards.show(cardPanel, showingAdvanced ? "advanced" : "lobby");
        else if (st != null && role != Role.NONE) cards.show(cardPanel, "play");
        else cards.show(cardPanel, "start");
    }

    /** Sets this lobby's settings to a default (the host checks every value; agreement starts over). */
    void useDefault(int index) {
        if (!inLobby() || index < 0 || index >= presets.size()) return;
        DuelDefaults.Preset p = presets.get(index);
        intent("LOAD", Duel.cleanLabel(p.name), p.toWire(me));
        showingAdvanced = false;
        closeDefaults();
    }

    void deleteDefault(int index, boolean ask) {
        if (index < 0 || index >= presets.size()) return;
        String name = presets.get(index).name;
        if (ask && JOptionPane.showConfirmDialog(this, "Delete the default \"" + name + "\"?", "Delete default",
                JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        List<DuelDefaults.Preset> next = new ArrayList<>(presets);
        next.remove(index);
        if (saveDefaults(next)) {
            expandedDefaults.remove(name);
            defaultsNote.setText("Deleted \"" + name + "\".");
        }
        rebuildDefaults();
    }

    private boolean saveDefaults(List<DuelDefaults.Preset> list) {
        try {
            DuelDefaults.save(list);
            presets = list;
            return true;
        } catch (IOException e) {
            defaultsNote.setText("Couldn't save to " + DuelDefaults.file() + ": " + e.getMessage());
            return false;
        }
    }

    private JPanel buildDefaultEditor() {
        JPanel outer = new JPanel(new GridBagLayout());
        outer.setBackground(BG);
        JPanel box = new JPanel();
        box.setOpaque(false);
        box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
        box.setPreferredSize(new Dimension(640, 850));

        edTitle.setFont(GameGUI.BOLD_FONT);
        edTitle.setForeground(ACCENT);
        edTitle.setBorder(new EmptyBorder(12, 0, 2, 0));
        add(box, edTitle);
        JPanel nameRow = row();
        nameRow.add(new JLabel("Name:"));
        edName.setFont(GameGUI.BOLD_FONT);
        nameRow.add(edName);
        add(box, nameRow);

        add(box, heading("Time"));
        add(box, timeRow("Your time:", edMyBase, edMyInc));
        add(box, timeRow("Opponent's time:", edOppBase, edOppInc));

        add(box, heading("Puzzles"));
        JPanel listRow = row();
        listRow.add(fixed(new JLabel("Puzzle lengths (# = 5x5):"), 190));
        edList.setToolTipText("Moves to win, separated by commas. Put # before a number for a 5x5 puzzle, e.g. 1, 2, #2, #3.");
        listRow.add(edList);
        add(box, listRow);
        JPanel pointsRow = row();
        pointsRow.add(fixed(new JLabel("Points for each length:"), 190));
        edPoints.setToolTipText("One number per entry of the length list, separated by commas. Empty = 1 point each.");
        pointsRow.add(edPoints);
        add(box, pointsRow);
        add(box, penRow("Your penalty:", edMyPen, "moves on every puzzle you attack"));
        add(box, penRow("Opponent's penalty:", edOppPen, "moves on every puzzle they attack"));

        add(box, heading("How minigames go"));
        JPanel gapRow = row();
        gapRow.add(new JLabel("Between minigames:"));
        gapRow.add(edGap);
        gapRow.add(new JLabel("then"));
        ((JSpinner.DefaultEditor) edGapSec.getEditor()).getTextField().setColumns(3);
        gapRow.add(edGapSec);
        gapRow.add(new JLabel("s timer"));
        add(box, gapRow);
        JPanel endRow = row();
        endRow.add(new JLabel("A minigame ends:"));
        endRow.add(edEnd);
        add(box, endRow);
        JLabel edEndTip = new JLabel(END_TIP);
        edEndTip.setFont(GameGUI.SMALL_FONT);
        edEndTip.setForeground(MUTED);
        add(box, edEndTip);
        JPanel lookRow = row();
        lookRow.add(new JLabel("Symbols:"));
        lookRow.add(edLook);
        add(box, lookRow);
        add(box, bonusRow("Attacker bonus:", edAtkBonus, edAtkInc));
        add(box, bonusRow("Defender bonus:", edDefBonus, edDefInc));
        edEngine.setOpaque(false);
        add(box, edEngine);
        edPlayAll.setOpaque(false);
        add(box, edPlayAll);
        edNoForced.setOpaque(false);
        edNoForced.setToolTipText(NO_FORCED_TIP);
        add(box, edNoForced);

        edProblem.setForeground(BAD);
        add(box, edProblem);
        JPanel buttons = row();
        JButton save = GameGUI.button("Save default", this::saveEditedDefault);
        save.setFont(GameGUI.BOLD_FONT);
        buttons.add(save);
        buttons.add(GameGUI.button("Cancel", this::cancelEditDefault));
        add(box, Box.createVerticalStrut(6));
        add(box, buttons);
        outer.add(box);
        return outer;
    }

    private static JComponent fixed(JComponent c, int w) {
        c.setPreferredSize(new Dimension(w, 22));
        return c;
    }

    private static JPanel timeRow(String label, JSpinner base, JSpinner inc) {
        JPanel r = row();
        r.add(fixed(new JLabel(label), 155));
        ((JSpinner.DefaultEditor) base.getEditor()).getTextField().setColumns(4);
        ((JSpinner.DefaultEditor) inc.getEditor()).getTextField().setColumns(3);
        r.add(base);
        r.add(new JLabel("seconds  +"));
        r.add(inc);
        r.add(new JLabel("per move"));
        return r;
    }

    private static JPanel penRow(String label, JSpinner spin, String after) {
        JPanel r = row();
        r.add(fixed(new JLabel(label), 155));
        r.add(new JLabel("+"));
        ((JSpinner.DefaultEditor) spin.getEditor()).getTextField().setColumns(3);
        r.add(spin);
        r.add(new JLabel(after));
        return r;
    }

    private static JPanel bonusRow(String label, JSpinner sec, JSpinner inc) {
        JPanel r = row();
        r.add(fixed(new JLabel(label), 155));
        r.add(new JLabel("+"));
        ((JSpinner.DefaultEditor) sec.getEditor()).getTextField().setColumns(3);
        ((JSpinner.DefaultEditor) inc.getEditor()).getTextField().setColumns(3);
        r.add(sec);
        r.add(new JLabel("seconds per puzzle  +"));
        r.add(inc);
        r.add(new JLabel("per move"));
        return r;
    }

    void newDefault() {
        openEditor(-1, new DuelDefaults.Preset(), "New default");
    }

    /** A new default holding this lobby's current settings (seen from this player's seat). */
    void newDefaultFromLobby() {
        if (!inLobby()) return;
        openEditor(-1, DuelDefaults.Preset.fromState(st, me), "New default from this lobby's settings");
    }

    void editDefault(int index) {
        if (index < 0 || index >= presets.size()) return;
        openEditor(index, presets.get(index), "Edit default");
    }

    private void openEditor(int index, DuelDefaults.Preset p, String title) {
        editIndex = index;
        editingDefault = true;
        edTitle.setText(title);
        edName.setText(p.name);
        edMyBase.setValue(p.myBase);
        edMyInc.setValue(p.myInc);
        edOppBase.setValue(p.oppBase);
        edOppInc.setValue(p.oppInc);
        edMyPen.setValue(p.myPen);
        edOppPen.setValue(p.oppPen);
        edList.setText(p.list);
        edPoints.setText(p.points);
        edGap.setSelectedIndex(DuelDefaults.clamp(p.gapMode, 0, Duel.GAP_NAMES.length - 1));
        edGapSec.setValue(p.gapSec);
        edEnd.setSelectedIndex(DuelDefaults.clamp(p.endMode, 0, 3));
        edLook.setSelectedIndex(DuelDefaults.clamp(p.look, 0, 2));
        edAtkBonus.setValue(p.atkBonus);
        edAtkInc.setValue(p.atkInc);
        edDefBonus.setValue(p.defBonus);
        edDefInc.setValue(p.defInc);
        edEngine.setSelected(p.engine);
        edPlayAll.setSelected(p.playAll);
        edNoForced.setSelected(p.noForced);
        edProblem.setText(" ");
        cards.show(cardPanel, "defaultEdit");
    }

    /** What the editor holds now. */
    DuelDefaults.Preset editedPreset() {
        commitSpinners(edMyBase, edMyInc, edOppBase, edOppInc, edMyPen, edOppPen, edGapSec, edAtkBonus, edAtkInc, edDefBonus, edDefInc);
        DuelDefaults.Preset p = new DuelDefaults.Preset();
        p.name = edName.getText().replaceAll("[\\t\\r\\n\\[\\]]", " ").trim();
        if (p.name.length() > 40) p.name = p.name.substring(0, 40).trim();
        p.myBase = (Integer) edMyBase.getValue();
        p.myInc = (Integer) edMyInc.getValue();
        p.oppBase = (Integer) edOppBase.getValue();
        p.oppInc = (Integer) edOppInc.getValue();
        p.myPen = (Integer) edMyPen.getValue();
        p.oppPen = (Integer) edOppPen.getValue();
        p.list = edList.getText().trim();
        p.points = edPoints.getText().trim();
        p.gapMode = edGap.getSelectedIndex();
        p.gapSec = (Integer) edGapSec.getValue();
        p.endMode = edEnd.getSelectedIndex();
        p.look = edLook.getSelectedIndex();
        p.atkBonus = (Integer) edAtkBonus.getValue();
        p.atkInc = (Integer) edAtkInc.getValue();
        p.defBonus = (Integer) edDefBonus.getValue();
        p.defInc = (Integer) edDefInc.getValue();
        p.engine = edEngine.isSelected();
        p.playAll = edPlayAll.isSelected();
        p.noForced = edNoForced.isSelected();
        return p;
    }

    private static void commitSpinners(JSpinner... spins) {
        for (JSpinner sp : spins) {
            try {
                sp.commitEdit();
            } catch (java.text.ParseException ignored) {
                // an unreadable number keeps the last good value
            }
        }
    }

    void saveEditedDefault() {
        DuelDefaults.Preset p = editedPreset();
        String problem = p.problem();
        for (int i = 0; problem == null && i < presets.size(); i++) {
            if (i != editIndex && presets.get(i).name.equalsIgnoreCase(p.name)) problem = "You already have a default called \"" + presets.get(i).name + "\".";
        }
        if (problem != null) {
            edProblem.setText(problem);
            return;
        }
        List<DuelDefaults.Preset> next = new ArrayList<>(presets);
        String oldName = editIndex >= 0 ? next.get(editIndex).name : null;
        if (editIndex >= 0) next.set(editIndex, p);
        else next.add(p);
        if (!saveDefaults(next)) {
            edProblem.setText(defaultsNote.getText());
            return;
        }
        if (oldName != null && expandedDefaults.remove(oldName)) expandedDefaults.add(p.name);
        editingDefault = false;
        defaultsNote.setText("Saved \"" + p.name + "\".");
        rebuildDefaults();
        cards.show(cardPanel, "defaults");
    }

    void cancelEditDefault() {
        editingDefault = false;
        rebuildDefaults();
        cards.show(cardPanel, "defaults");
    }

    // =====================================================================
    // Hosting and joining
    // =====================================================================

    String myName() {
        String n = Duel.cleanName(nameField.getText());
        return n.isEmpty() ? (role == Role.HOST ? "Host" : "Guest") : n;
    }

    void hostGame() {
        if (role != Role.NONE) return;
        try {
            server = Duel.Server.open();
        } catch (IOException e) {
            startStatus.setText("Couldn't start hosting: " + e.getMessage());
            return;
        }
        role = Role.HOST;
        me = 0;
        match = new Duel.Match(gui.four, gui.five, myName(), new Random());
        match.s.saving[0] = duelLog != null;
        responder = new Duel.DiscoveryResponder(match.s.names[0], server.port());
        server.acceptLoop(socket -> SwingUtilities.invokeLater(() -> guestArrived(socket)));
        addressText = null;
        showAddresses(Duel.localAddresses());
        lastAddressCheck = System.currentTimeMillis();
        publish();
    }

    /** What the address line last said, and when the addresses were last looked up. */
    private String addressText;
    private long lastAddressCheck;
    private volatile boolean checkingAddresses;

    /**
     * The host's address line: the address(es) to type in "Join by address", or that there isn't one while offline.
     * Looked up again every few seconds while hosting, so it follows going offline/online and Tailscale connecting.
     */
    void showAddresses(List<String> addrs) {
        if (server == null) return;
        String port = server.port() == Duel.TCP_PORT ? "" : ":" + server.port();
        List<String> lan = new ArrayList<>(), tail = new ArrayList<>();
        for (String ad : addrs) (Duel.isTailscale(ad) ? tail : lan).add(ad + port);
        StringBuilder a = new StringBuilder();
        if (lan.isEmpty() && tail.isEmpty()) {
            a.append("<b>You're offline, so there's no address for the other player yet.</b> It appears here by itself "
                    + "as soon as you're connected again.");
        } else {
            if (!tail.isEmpty()) {
                a.append("<b>Over Tailscale: the other player types ").append(String.join(" or ", tail))
                        .append(" in \"Join by address\".</b><br>");
            }
            a.append("Others can find this game on your network");
            if (!lan.isEmpty()) a.append(", or join by typing ").append(String.join(" or ", lan));
            a.append(".");
            if (tail.isEmpty()) {
                a.append(" To play someone who isn't on your network, see \"How to play online\" on the start screen.");
            }
        }
        String text = "<html><div style='width:470px'>" + a + "</div></html>";
        if (!text.equals(addressText)) {
            addressText = text;
            addressLabel.setText(text);
        }
    }

    /** Every few seconds while hosting a lobby: look the addresses up again (off the screen's thread). */
    private void recheckAddresses(long now) {
        if (role != Role.HOST || robot || server == null || checkingAddresses || now - lastAddressCheck < 2000) return;
        lastAddressCheck = now;
        checkingAddresses = true;
        Thread t = new Thread(() -> {
            List<String> addrs = Duel.localAddresses();
            SwingUtilities.invokeLater(() -> {
                checkingAddresses = false;
                if (role == Role.HOST && server != null) showAddresses(addrs);
            });
        }, "Puzzle Duel addresses");
        t.setDaemon(true);
        t.start();
    }


    /**
     * Test mode: a full match on this device against a robot in the guest seat. Nothing goes over the network;
     * the robot sends its actions straight to the Match, so the same rules and clocks apply as in a real game.
     */
    void playRobot() {
        if (role != Role.NONE) return;
        role = Role.HOST;
        me = 0;
        robot = true;
        robotTurnKey = "";
        match = new Duel.Match(gui.four, gui.five, myName(), new Random());
        match.guestJoined(ROBOT_NAME);
        match.s.message = "Test match against a robot that plays a best move, picked like a person would.";
        publish();
    }

    /**
     * The robot's side of the match. It agrees once you agree, presses Next only when both players must
     * (so it never rushes you past a review), and in a puzzle plays a best move (humanlike) after a short pause:
     * as attacker the fastest win, as defender the slowest loss.
     */
    private void robotAct(long now) {
        Duel.State s = match.s;
        String err = null;
        boolean acted = false;
        if (Duel.LOBBY.equals(s.phase)) {
            if (s.agreed[0] && !s.agreed[1]) {
                err = match.handle(1, new String[]{"AGREE", "1"}, now);
                acted = true;
            }
        } else if (Duel.RESULT.equals(s.phase)) {
            if (s.gapMode == Duel.GAP_BOTH_NEXT && !s.next[1]) {
                err = match.handle(1, new String[]{"NEXT"}, now);
                acted = true;
            }
        } else if (Duel.PLAY.equals(s.phase) && s.board >= 0 && s.playerOfSymbol(view(s.size).r.turn(s.board)) == 1) {
            String key = s.index + "/" + s.board;
            if (!key.equals(robotTurnKey)) {           // the robot's turn just started: think for a moment
                robotTurnKey = key;
                robotMoveAt = now + ROBOT_THINK_MS;
            } else if (now >= robotMoveAt) {
                long next = view(s.size).computerMove(s.board);   // humanlike, unless that's switched off
                int[] mv = next < 0 ? null : view(s.size).r.moveBetween(s.board, next);
                if (mv != null) {
                    err = match.handle(1, new String[]{"MOVE", String.valueOf(mv[0]), String.valueOf(mv[1])}, now);
                    acted = true;
                }
            }
        }
        if (err != null) flash("Robot: " + err);
        if (acted) publish();
    }

    /** A connection reached the hosting device. Only one guest at a time. */
    private void guestArrived(Socket socket) {
        Duel.Connection c;
        try {
            c = new Duel.Connection(socket);
        } catch (IOException e) {
            return;
        }
        if (role != Role.HOST || guestConn != null) {
            c.send("BYE\t" + "That game already has two players.");
            c.close();
            return;
        }
        final Duel.Connection conn = c;
        conn.start(line -> SwingUtilities.invokeLater(() -> guestLine(conn, line)),
                () -> SwingUtilities.invokeLater(() -> guestGone(conn)));
    }

    private void guestLine(Duel.Connection conn, String line) {
        String[] parts = line.split("\t", -1);
        if (parts[0].equals("HELLO")) {
            if (parts.length < 3 || !parts[1].equals(Duel.PROTOCOL)) {
                conn.send("BYE\tThis game uses a different version of the program.");
                conn.close();
                return;
            }
            if (guestConn != null && guestConn != conn) {
                conn.send("BYE\tThat game already has two players.");
                conn.close();
                return;
            }
            guestConn = conn;
            match.guestJoined(parts[2]);
            publish();
            return;
        }
        if (conn != guestConn) return;
        String err = match.handle(1, parts, System.currentTimeMillis());
        if (err != null) conn.send("ERR\t" + err);
        publish();
    }

    private void guestGone(Duel.Connection conn) {
        if (conn != guestConn || role != Role.HOST) return;
        guestConn = null;
        match.guestLeft();
        publish();
    }

    void refreshFound() {
        refreshButton.setEnabled(false);
        startStatus.setText("Looking for games on your network\u2026");
        new SwingWorker<List<Duel.Found>, Void>() {
            @Override
            protected List<Duel.Found> doInBackground() {
                return Duel.discover(1500);
            }

            @Override
            protected void done() {
                refreshButton.setEnabled(true);
                foundModel.clear();
                try {
                    for (Duel.Found f : get()) foundModel.addElement(f);
                } catch (Exception ignored) {
                }
                if (!foundModel.isEmpty()) foundList.setSelectedIndex(0);
                startStatus.setText(foundModel.isEmpty()
                        ? "No games found on your network. Ask the other player to host, or join by address."
                        : "Pick a game and press Join (or double-click it).");
            }
        }.execute();
    }

    void joinSelected() {
        Duel.Found f = foundList.getSelectedValue();
        if (f == null) {
            startStatus.setText("Pick a game from the list first (press Look again if it's empty).");
            return;
        }
        join(f.host, f.port);
    }

    void joinAddress() {
        String text = addressField.getText().trim();
        if (text.isEmpty()) {
            startStatus.setText("Type the host's address first.");
            return;
        }
        String host = text;
        int port = Duel.TCP_PORT;
        int colon = text.lastIndexOf(':');
        if (colon > 0 && text.indexOf(':') == colon) {   // host:port (not an IPv6 address)
            try {
                port = Integer.parseInt(text.substring(colon + 1).trim());
                host = text.substring(0, colon).trim();
            } catch (NumberFormatException e) {
                startStatus.setText("The port after ':' must be a number.");
                return;
            }
        }
        join(host, port);
    }

    void join(String host, int port) {
        if (role != Role.NONE) return;
        startStatus.setText("Connecting to " + host + "\u2026");
        final String name = myName();
        new SwingWorker<Duel.Connection, Void>() {
            @Override
            protected Duel.Connection doInBackground() throws Exception {
                return Duel.Connection.connect(host, port, 5000);
            }

            @Override
            protected void done() {
                Duel.Connection c;
                try {
                    c = get();
                } catch (Exception e) {
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    startStatus.setText("Couldn't connect to " + host + ": " + cause.getMessage()
                            + ". Check the address, that the other player is hosting, and that a firewall isn't blocking it.");
                    return;
                }
                role = Role.GUEST;
                me = 1;
                hostConn = c;
                c.start(line -> SwingUtilities.invokeLater(() -> hostLine(c, line)),
                        () -> SwingUtilities.invokeLater(() -> hostGone(c)));
                c.send("HELLO\t" + Duel.PROTOCOL + "\t" + name);
                if (duelLog != null) c.send("SAVING\t1");
                startStatus.setText("Connected. Waiting for the host\u2026");
            }
        }.execute();
    }

    private void hostLine(Duel.Connection c, String line) {
        if (c != hostConn) return;
        String[] parts = line.split("\t", 2);
        switch (parts[0]) {
            case "STATE":
                show(Duel.State.decode(parts[1]));
                break;
            case "ERR":
                flash(parts.length > 1 ? parts[1] : "");
                break;
            case "BYE":
                String why = parts.length > 1 ? parts[1] : "The host ended the game.";
                hostConn = null;
                c.close();
                backToStart(why);
                break;
            default:
                break;
        }
    }

    private void hostGone(Duel.Connection c) {
        if (c != hostConn) return;
        hostConn = null;
        backToStart("Lost the connection to the host.");
    }

    void leave() {
        if (role == Role.HOST) {
            if (guestConn != null) {
                guestConn.send("BYE\t" + match.s.names[0] + " stopped hosting.");
                guestConn.close();
            }
            guestConn = null;
            if (responder != null) responder.close();
            if (server != null) server.close();
            server = null;
            responder = null;
            match = null;
        } else if (role == Role.GUEST && hostConn != null) {
            Duel.Connection c = hostConn;
            hostConn = null;
            c.close();
        }
        backToStart(" ");
    }

    /** Leaves the end-of-match screen for the lobby (asking for a rematch, or joining the other player who already left). */
    private void backToLobby() {
        wantLobby = true;
        if (frozenOver != null) {
            Duel.State live = pendingLive;
            frozenOver = pendingLive = null;
            show(live);
            intent("HERE");                               // tells the other player, waiting in the lobby, that we're back
        } else {
            intent("LOBBY");
        }
    }

    private void backToStart(String message) {
        frozenOver = pendingLive = null;
        wantLobby = false;
        listSync.reset();
        pointsSync.reset();
        showingAdvanced = false;
        lookNames = "";
        role = Role.NONE;
        robot = false;
        st = null;
        shownBoard = -2;
        shownSize = 0;
        shownEngineKey = "";
        shownCenter = "";
        if (analysis != null) analysis.close();
        startStatus.setText(message);
        if (defaultsFrom != null) {                       // stay on the defaults screens; they now go back to the start
            defaultsFrom = "start";
            rebuildDefaults();
            defaultsNote.setText(message);
        } else {
            cards.show(cardPanel, "start");
        }
        refreshFound();
    }

    /** Called when the screen is opened from the menu. */
    void opened() {
        if (role == Role.NONE && foundModel.isEmpty()) refreshFound();
    }

    // =====================================================================
    // Actions and updates
    // =====================================================================

    /** Something the local player did: applied directly on the host, sent to the host from the guest. */
    void intent(String... msg) {
        if (role == Role.HOST) {
            String err = match.handle(0, msg, System.currentTimeMillis());
            if (err != null) flash(err);
            publish();
        } else if (role == Role.GUEST && hostConn != null) {
            hostConn.send(String.join("\t", msg));
        }
    }

    /** Host only: send the state to the guest and show it here. */
    private void publish() {
        if (match == null) return;
        String encoded = match.s.encode();
        if (guestConn != null) guestConn.send("STATE\t" + encoded);
        lastBroadcast = System.currentTimeMillis();
        show(Duel.State.decode(encoded));
    }

    private void tick() {
        long now = System.currentTimeMillis();
        if (role == Role.HOST && match != null) {
            String phase = match.s.phase;
            int index = match.s.index;
            match.tick(now);
            if (robot) robotAct(now);
            boolean changed = !phase.equals(match.s.phase) || index != match.s.index;
            boolean timed = !Duel.LOBBY.equals(match.s.phase) && !Duel.OVER.equals(match.s.phase);
            if (changed || (timed && now - lastBroadcast >= 500)) publish();   // regular clock sync
            if (Duel.LOBBY.equals(match.s.phase)) recheckAddresses(now);
        }
        if (st != null) updateClocks();
    }

    private void sendName() {
        if (updating || st == null || !Duel.LOBBY.equals(st.phase)) return;
        String name = Duel.cleanName(lobbyNameField.getText());
        if (name.isEmpty()) {
            lobbyNameField.setText(st.names[me]);
            return;
        }
        if (name.equals(st.names[me])) return;
        nameField.setText(name);                          // remembered for the next game too
        if (role == Role.HOST && responder != null) responder.setName(name);
        intent("NAME", name);
    }

    private void toggleAgree() {
        if (st == null) return;
        if (!st.agreed[me] && gui.five == null && Duel.usesFive(st.list)) {
            flash("The list has 5x5 puzzles (#), but this device doesn't have the 5x5 file (" + Rules.Five.FILE_NAME + ").");
            return;
        }
        intent("AGREE", st.agreed[me] ? "0" : "1");
    }

    /**
     * A text setting both players edit (the length list, the points list). Your edit is shared about 0.4 s after
     * you stop typing; a change by the other player shows up straight away, unless you're in the middle of typing.
     * A box you haven't typed in never sends anything, so it can't undo the other player's change.
     */
    class SyncedField {
        final JTextField field;
        final String key, what;
        final java.util.function.Supplier<String> shared;
        final java.util.function.Consumer<String> validate;   // throws IllegalArgumentException when invalid
        final Runnable info;
        final Timer timer;
        boolean dirty;                                    // you typed here and it hasn't been shared yet
        String lastSeen = "";                             // the last shared value, to spot the other player's changes

        SyncedField(JTextField field, String key, String what, java.util.function.Supplier<String> shared,
                    java.util.function.Consumer<String> validate, Runnable info) {
            this.field = field;
            this.key = key;
            this.what = what;
            this.shared = shared;
            this.validate = validate;
            this.info = info;
            timer = new Timer(400, e -> send());
            timer.setRepeats(false);
            field.addActionListener(e -> send());
            field.addFocusListener(new FocusAdapter() {
                @Override
                public void focusLost(FocusEvent e) {
                    send();
                    revertInvalid();
                }
            });
            field.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                public void insertUpdate(javax.swing.event.DocumentEvent e) {
                    typed();
                }

                public void removeUpdate(javax.swing.event.DocumentEvent e) {
                    typed();
                }

                public void changedUpdate(javax.swing.event.DocumentEvent e) {
                    typed();
                }
            });
        }

        private void typed() {
            info.run();
            if (updating) return;                         // a change from the other player, not typing
            dirty = true;
            timer.restart();
        }

        void send() {
            timer.stop();
            if (updating || !dirty || st == null || !Duel.LOBBY.equals(st.phase)) return;
            String text = field.getText().trim();
            if (text.equals(shared.get())) {
                dirty = false;
                return;
            }
            try {
                validate.accept(text);
            } catch (IllegalArgumentException e) {
                info.run();                               // half-typed or invalid: stays here, nothing is shared
                return;
            }
            dirty = false;
            intent("SET", key, text);
        }

        /** Leaving the box with something invalid puts the shared value back, so both players see the same. */
        private void revertInvalid() {
            if (st == null || !Duel.LOBBY.equals(st.phase) || !dirty) return;
            updating = true;
            field.setText(shared.get());
            updating = false;
            dirty = false;
            info.run();
            flash("That " + what + " wasn't valid, so the shared one was put back.");
        }

        /** Shows the shared value (called with updating set, whenever a new state arrives). */
        void refresh() {
            String v = shared.get();
            boolean changedByOther = !v.equals(lastSeen);
            lastSeen = v;
            if (!timer.isRunning() && (!dirty || changedByOther)) {
                if (!field.getText().trim().equals(v)) {
                    int caret = Math.min(field.getCaretPosition(), v.length());
                    field.setText(v);
                    field.setCaretPosition(caret);
                }
                dirty = false;
            }
        }

        void reset() {
            timer.stop();
            dirty = false;
            lastSeen = "";
        }
    }

    private void showPointsInfo() {
        String text = pointsField.getText();
        try {
            int[] lengths;
            try {
                lengths = Duel.parseList(st == null ? Duel.DEFAULT_LIST : st.list);
            } catch (IllegalArgumentException e) {
                lengths = null;
            }
            int[] pts = Duel.parsePoints(text, lengths == null ? -1 : lengths.length);
            pointsInfo.setForeground(MUTED);
            if (text.trim().isEmpty()) {
                pointsInfo.setText("Empty: every minigame is worth 1 point.");
            } else if (lengths != null) {
                StringBuilder sb = new StringBuilder("Each entry's two minigames: ");
                for (int i = 0; i < pts.length; i++) {
                    if (i > 0) sb.append(", ");
                    sb.append("win in ").append(Duel.entryText(lengths[i])).append(" \u2192 ").append(pts[i]).append(pts[i] == 1 ? " pt" : " pts");
                }
                pointsInfo.setText("<html><div style='width:500px'>" + sb + ". Changes are shared as you type.</div></html>");
            }
        } catch (IllegalArgumentException e) {
            pointsInfo.setForeground(BAD);
            pointsInfo.setText("<html><div style='width:500px'>" + e.getMessage() + "</div></html>");
        }
    }

    /** One line on the main lobby saying what the advanced settings are, so nothing there is a surprise. */
    private String advancedSummaryText(String n0, String n1) {
        List<String> parts = new ArrayList<>();
        parts.add("Between minigames: " + Duel.GAP_NAMES[Math.max(0, Math.min(2, st.gapMode))].toLowerCase()
                + (st.gapSec > 0 ? " (" + st.gapSec + " s)" : " (no timer)"));
        if (st.penalty[0] > 0) parts.add("penalty for " + n0 + ": +" + st.penalty[0]);
        if (st.penalty[1] > 0) parts.add("penalty for " + n1 + ": +" + st.penalty[1]);
        if (!st.points.trim().isEmpty()) parts.add("points: " + st.points);
        if (st.toEnd) parts.add("puzzles are played to the end");
        if (!st.defEngine) parts.add("no engine for the defender");
        if (st.playAll) parts.add("every minigame is played");
        if (st.noForced) parts.add("no puzzles with only one safe first move");
        if (st.noLimit) parts.add("no move limit");
        if (st.atkBonus > 0 || st.atkInc > 0) parts.add("attacker bonus +" + st.atkBonus + " s, +" + st.atkInc + " s per move");
        if (st.defBonus > 0 || st.defInc > 0) parts.add("defender bonus +" + st.defBonus + " s, +" + st.defInc + " s per move");
        if (st.look != Duel.LOOK_DRAWN) parts.add("symbols: " + n0 + " always " + (st.look == Duel.LOOK_HOST_X ? "X" : "O")
                + ", " + n1 + " always " + (st.look == Duel.LOOK_HOST_X ? "O" : "X"));
        if (parts.size() == 1) parts.add("everything else standard");
        return String.join("; ", parts) + ".";
    }

    private void showListInfo() {
        try {
            int[] list = Duel.parseList(listField.getText());
            int fives = 0;
            for (int e : list) if (Duel.isFive(e)) fives++;
            listInfo.setForeground(MUTED);
            listInfo.setText("<html><div style='width:470px'>" + list.length + (list.length == 1 ? " entry" : " entries")
                    + (fives == 0 ? "" : " (" + fives + " on 5x5)") + ", each played twice: " + 2 * list.length + " minigames. "
                    + (fives > 0 && gui.five == null ? "<font color='#b42d28'>This device doesn't have the 5x5 file.</font> " : "")
                    + "Changes are shared as you type.</div></html>");
        } catch (IllegalArgumentException e) {
            listInfo.setForeground(BAD);
            listInfo.setText(e.getMessage());
        }
    }

    /** With a penalty, spells out the lengths each player will actually attack. */
    private void showPenaltyInfo(String n0, String n1) {
        if (st.penalty[0] == 0 && st.penalty[1] == 0) {
            penaltyInfo.setText(" ");
            return;
        }
        int[] list;
        try {
            list = Duel.parseList(st.list);
        } catch (IllegalArgumentException e) {
            penaltyInfo.setText(" ");
            return;
        }
        StringBuilder sb = new StringBuilder("With the penalties (lengths are capped at " + Duel.MAX_N + " on 4x4 and "
                + Duel.MAX_N5 + " on 5x5): ");
        for (int p = 0; p < 2; p++) {
            sb.append(p == 0 ? n0 : n1).append(" attacks ");
            for (int i = 0; i < list.length; i++) {
                if (i > 0) sb.append(", ");
                sb.append(Duel.isFive(list[i]) ? "#" : "").append(Duel.attackLength(list[i], st.penalty[p]));
            }
            sb.append(p == 0 ? ". " : ".");
        }
        penaltyInfo.setText("<html><div style='width:470px'>" + sb + "</div></html>");
    }

    private void flash(String message) {
        if (st != null && Duel.LOBBY.equals(st.phase)) {
            lobbyMessage.setForeground(BAD);
            lobbyMessage.setText(message);
            advMessage.setForeground(BAD);
            advMessage.setText(message);
        } else {
            statusLabel.setForeground(BAD);
            statusLabel.setText(message);
        }
    }

    /** Shows a state from the host (or from our own Match when hosting). */
    void show(Duel.State s) {
        if (duelLog != null && !robot) duelLog.onState(s, gui.four, gui.five, me);
        if (frozenOver != null) {                         // still looking at the end of the match
            pendingLive = s;
            return;
        }
        if (st != null && Duel.OVER.equals(st.phase) && Duel.LOBBY.equals(s.phase) && !wantLobby) {
            // The other player went back to the lobby: stay on the end screen until this player leaves it too
            frozenOver = st;
            pendingLive = s;
            betweenWait.setVisible(true);
            banner(betweenWait, true);
            setWrappedCenter(betweenWait, "\u2190 " + st.names[1 - me] + " has gone back to the lobby for a rematch. "
                    + "Press the button below when you're ready to join them.");
            rematchButton.setText("Back to the lobby (" + st.names[1 - me] + " is there)");
            return;
        }
        wantLobby = false;
        rematchButton.setText("Back to lobby for a rematch");
        st = s;
        stAt = System.currentTimeMillis();
        if (Duel.LOBBY.equals(s.phase)) {
            showLobby();
            if (defaultsFrom == null) cards.show(cardPanel, showingAdvanced ? "advanced" : "lobby");
            else if (defaultsBuiltForLobby != inLobby()) rebuildDefaults();
        } else {
            showingAdvanced = false;                      // after the match, the lobby opens on the main settings
            defaultsFrom = null;                          // the match started: the defaults screens close
            editingDefault = false;
            showPlay();
            cards.show(cardPanel, "play");
        }
    }

    private String who(int player) {
        return player == me ? st.names[player] + " (you)" : st.names[player];
    }

    /** The symbol a player is shown with (the "Symbols" setting can fix it for the whole match). */
    private String sym(int player) {
        return st.shownSymbol(player) == 0 ? "X" : "O";
    }

    private void showLobby() {
        updating = true;
        boolean guest = st.guestConnected;
        playersLabel.setText(guest ? who(0) + " vs " + who(1) : "Waiting for someone to join\u2026");
        List<String> savers = new ArrayList<>();
        for (int p = 0; p < 2; p++) if (st.saving[p] && (p == 0 || guest) && !robot) savers.add(st.names[p]);
        savingLabel.setText(savers.isEmpty() ? " " : "Duels in this lobby are saved on " + String.join(" and ", savers)
                + (savers.size() == 1 ? "'s computer" : "'s computers") + " (moves and times, to study how people play).");
        addressLabel.setVisible(role == Role.HOST && !guest);
        String n0 = st.names[0], n1 = guest ? st.names[1] : "the other player";
        if (!lobbyNameField.isFocusOwner()) lobbyNameField.setText(st.names[me]);
        for (int p = 0; p < 2; p++) {
            timeLabels[p].setText("Time for " + (p == 0 ? n0 : n1) + (p == me ? " (you):" : ":"));
            baseSpin[p].setValue(st.baseSec[p]);
            incSpin[p].setValue(st.incSec[p]);
            penLabels[p].setText("Penalty for " + (p == 0 ? n0 : n1) + (p == me ? " (you):" : ":"));
            penSpin[p].setValue(st.penalty[p]);
        }
        gapBox.setSelectedIndex(st.gapMode);
        gapSpin.setValue(st.gapSec);
        showPenaltyInfo(n0, n1);
        listSync.refresh();
        pointsSync.refresh();
        endBox.setSelectedIndex((st.toEnd ? 2 : 0) + (st.noLimit ? 1 : 0));
        String names = n0 + "\t" + n1;
        if (!names.equals(lookNames)) {               // the choices name the players
            lookNames = names;
            lookModel.removeAllElements();
            lookModel.addElement("As drawn (can change every minigame)");
            lookModel.addElement(n0 + " always X, " + n1 + " always O");
            lookModel.addElement(n0 + " always O, " + n1 + " always X");
        }
        lookBox.setSelectedIndex(Math.max(0, Math.min(2, st.look)));
        engineBox.setSelected(st.defEngine);
        playAllBox.setSelected(st.playAll);
        noForcedBox.setSelected(st.noForced);
        bonusSpin[0].setValue(st.atkBonus);
        bonusSpin[1].setValue(st.defBonus);
        bonusIncSpin[0].setValue(st.atkInc);
        bonusIncSpin[1].setValue(st.defInc);
        showPointsInfo();
        String problem = Duel.startProblem(st);
        problemLabel.setVisible(problem != null);
        problemLabel.setText(problem == null ? " " : "<html><div style='width:470px'>Can't start yet: " + problem
                + " (see Advanced settings)</div></html>");
        advancedSummary.setText("<html><div style='width:470px'>" + advancedSummaryText(n0, n1) + "</div></html>");
        showListInfo();
        agreeButton.setEnabled(guest);
        agreeButton.setText(st.agreed[me] ? "Cancel agreement" : "Agree and start");
        String other = guest ? st.names[1 - me] : "The other player";
        String a = robot ? "Test match: the robot agrees as soon as you press Agree and start."
                : !guest ? "The match can start once someone joins and you both agree."
                : (st.agreed[me] ? "\u2713 You agreed. " : "You haven't agreed yet. ")
                + (st.agreed[1 - me] ? "\u2713 " + other + " agreed." : other + " hasn't agreed yet.")
                + " Changing any setting cancels both agreements.";
        if (guest && st.atEnd[1 - me]) {
            a = "<b><font color='#263a6c'>" + other + " is still looking at the end of the match. A notice appears here "
                    + "when they're back.</font></b> " + a;
        }
        agreeStatus.setText("<html><div style='width:470px'>" + a + "</div></html>");
        advAgreeStatus.setText("<html><div style='width:500px'>" + a + "</div></html>");
        // "... is back in the lobby." stands out until the next message replaces it
        boolean arrived = st.message.endsWith(" is back in the lobby.");
        for (JLabel l : new JLabel[]{lobbyMessage, advMessage}) {
            banner(l, arrived);
            l.setForeground(arrived ? GOOD : MUTED);
            l.setText(st.message.isEmpty() ? " " : arrived ? "\u2713 " + st.message + " You can both agree to start the rematch." : st.message);
        }
        updating = false;
    }

    private void showPlay() {
        int a = st.attacker, d = 1 - a;
        boolean over = Duel.OVER.equals(st.phase);
        scoreLabel.setText(st.names[0] + "  " + st.scores[0] + " \u2013 " + st.scores[1] + "  " + st.names[1]);
        if (over) {
            minigameLabel.setText("Match over after " + st.results.size() + " of " + st.total + " minigames");
            GameGUI.setWrapped(roleLabel, " ", MUTED);
            movesLeftLabel.setText(st.winner == 2 ? "Draw" : st.names[st.winner] + " wins!");
            movesLeftLabel.setForeground(st.winner == me ? GOOD : st.winner == 2 ? ACCENT : BAD);
        } else {
            int pen = st.attacker >= 0 ? st.penalty[st.attacker] : 0;
            String penText = pen == 0 ? "" : "  (" + st.baseN + " + " + pen + " penalty"
                    + (st.baseN + pen > Duel.maxLength(st.size) ? ", capped at " + Duel.maxLength(st.size) : "") + ")";
            minigameLabel.setText("Minigame " + (st.index + 1) + " of " + st.total + "  \u00b7  " + st.size + "x" + st.size
                    + "  \u00b7  win in " + st.n + penText);
            String r = a == me ? "You attack with " + sym(me) + ": win within " + st.n + (st.n == 1 ? " move." : " moves.")
                    : "You defend with " + sym(me) + ": " + st.names[a] + " has to win within " + st.n + (st.n == 1 ? " move." : " moves.");
            GameGUI.setWrapped(roleLabel, r, Color.DARK_GRAY);
            movesLeftLabel.setText(st.movesLeft + (st.movesLeft == 1 ? " move left" : " moves left"));
            movesLeftLabel.setForeground(ACCENT);
        }
        rematchButton.setVisible(over);
        exportMatchButton.setVisible(over && !st.results.isEmpty());
        // Next puzzle: only while waiting between minigames, and only until this player has pressed it
        nextButton.setVisible(Duel.RESULT.equals(st.phase));
        nextButton.setEnabled(Duel.RESULT.equals(st.phase) && !st.next[me]);

        // Between puzzles nobody sees the board: the centre shows the result card instead
        boolean playing = Duel.PLAY.equals(st.phase);
        String center = playing ? "board" : "between";
        if (!center.equals(shownCenter)) {
            shownCenter = center;
            centerCards.show(centerPanel, center);
            boardPanel.clearSelection();
            if (playing) analysis.close();      // the review sidebar closes when the next puzzle starts
        }
        if (playing) {
            setBadge(myBadge, me, true);
            setBadge(oppBadge, 1 - me, false);
        } else {
            showBetween();
            movesLeftLabel.setText(" ");
        }

        // Board: only reset it when the position changes, so a half-made move isn't lost on a clock update
        if (st.board != shownBoard || st.size != shownSize) {
            boardPanel.view = vw();                       // 4x4 or 5x5, as the minigame's list entry says
            boardPanel.setBoard(st.board);
            shownBoard = st.board;
            shownSize = st.size;
        }
        boardPanel.swapSymbols = st.swapped();            // display only: the "Symbols" setting
        boardPanel.lastMove = st.lastFrom >= 0 ? new int[]{st.lastFrom, st.lastTo} : null;
        boardPanel.winLine = st.board >= 0 ? vw().winningSquares(st.board) : Collections.emptySet();

        // Engine: only the defender sees it
        boolean showEngine = playing && d == me && st.defEngine && st.board >= 0;
        enginePanel.setVisible(showEngine);
        String engineKey = showEngine + "/" + st.size + "/" + st.board + "/" + st.phase + "/" + st.movesLeft + "/" + st.swapped();
        if (engineKey.equals(shownEngineKey)) {
            updateResults();
            updateClocks();
            return;
        }
        shownEngineKey = engineKey;
        engineModel.setRowCount(0);
        engineColors.clear();
        boardPanel.arrow = null;
        if (showEngine) {
            GameGUI.View v = vw();
            int toMove = v.r.turn(st.board);
            List<GameGUI.MoveEval> evals = v.evaluateMoves(st.board);
            for (GameGUI.MoveEval e : evals) {
                engineModel.addRow(new Object[]{v.moveText(st.board, e.next, st.swapped()), e.resultLabel()});
                engineColors.add(e.color());
            }
            int need = (v.r.distance(st.board) + 1) / 2;
            String side = toMove == st.symbolOf(me) ? "Your moves, best first. " : st.names[a] + "'s moves, best first. ";
            engineInfo.setText("<html><div style='width:300px'>" + side + (v.gameOverText(st.board, false) == null
                    ? st.names[a] + " needs " + need + " more " + (need == 1 ? "move" : "moves") + " with best play, and has "
                    + st.movesLeft + ".</div></html>" : "</div></html>"));
            if (!evals.isEmpty() && Duel.PLAY.equals(st.phase)) {
                boardPanel.arrow = new int[]{evals.get(0).from, evals.get(0).to};
            }
        }
        boardPanel.repaint();
        updateResults();
        updateClocks();
    }

    private String shownEngineKey = "";

    /** A big X or O, drawn like the board pieces. */
    static Icon symbolIcon(int symbol, int size) {
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(size, size, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setStroke(new BasicStroke(size * 0.14f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.setColor(symbol == 0 ? GameGUI.X_COLOR : GameGUI.O_COLOR);
        double m = size * 0.2;
        if (symbol == 0) {
            g.draw(new java.awt.geom.Line2D.Double(m, m, size - m, size - m));
            g.draw(new java.awt.geom.Line2D.Double(m, size - m, size - m, m));
        } else {
            g.draw(new java.awt.geom.Ellipse2D.Double(m, m, size - 2 * m, size - 2 * m));
        }
        g.dispose();
        return new ImageIcon(img);
    }

    /** "You \u00b7 X / ATTACKING: win within 3 moves", coloured by role. */
    private void setBadge(JLabel badge, int player, boolean big) {
        int symbol = st.shownSymbol(player);
        boolean attacking = player == st.attacker;
        String who = player == me ? "You" : st.names[player];
        String moves = st.n + (st.n == 1 ? " move" : " moves") + (st.size == 5 ? " (5x5)" : "");
        String detail = st.noLimit
                ? (attacking ? "must win (a win in " + moves + ", no move limit)"
                : "must stop " + (st.attacker == me ? "you" : st.names[st.attacker]) + " winning (no move limit)")
                : attacking ? "must win within " + moves
                : "must stop " + (st.attacker == me ? "you" : st.names[st.attacker]) + " winning within " + moves;
        if (st.worth != 1) detail += " &middot; worth " + st.worth + (st.worth == 1 ? " point" : " points");
        badge.setIcon(symbolIcon(symbol, big ? 44 : 32));
        badge.setBackground(attacking ? ATTACK_BG : DEFEND_BG);
        String fg = attacking ? "#ba5412" : "#2458aa";
        badge.setText("<html><span style='font-size:" + (big ? 17 : 13) + "pt'><b>" + who + " play" + (player == me ? "" : "s") + " "
                + (symbol == 0 ? "X" : "O") + "</b></span><br><span style='font-size:" + (big ? 13 : 11) + "pt;color:" + fg + "'><b>"
                + (attacking ? "ATTACKING" : "DEFENDING") + "</b> &middot; " + detail + "</span></html>");
    }

    /** Fills the card shown between puzzles and at the end of the match. */
    private void showBetween() {
        Duel.Result last = st.results.isEmpty() ? null : st.results.get(st.results.size() - 1);
        boolean over = Duel.OVER.equals(st.phase);
        boolean countdown = Duel.COUNTDOWN.equals(st.phase);
        betweenScore.setText(st.names[0] + "  " + st.scores[0] + " \u2013 " + st.scores[1] + "  " + st.names[1]);
        if (over) {
            betweenKicker.setText("MATCH OVER");
            betweenTitle.setText(st.winner == 2 ? "It's a draw" : st.winner == me ? "You win the match!" : st.names[st.winner] + " wins the match");
            betweenTitle.setForeground(st.winner == me ? GOOD : st.winner == 2 ? ACCENT : BAD);
            setWrappedCenter(betweenReason, st.message);
        } else if (last == null) {
            betweenKicker.setText("GET READY");
            betweenTitle.setText("First puzzle");
            betweenTitle.setForeground(ACCENT);
            setWrappedCenter(betweenReason, " ");
        } else {
            betweenKicker.setText("PUZZLE " + st.results.size() + " OVER");
            boolean iLost = last.loser() == me;
            String title;
            if (last.attacker == me) title = last.attackerWon ? "You solved it! +" + last.points : "You didn't solve it";
            else title = last.attackerWon ? st.names[last.attacker] + " solved it" : "You held them off!";
            betweenTitle.setText(title);
            betweenTitle.setForeground(iLost ? BAD : GOOD);
            setWrappedCenter(betweenReason, last.reason);
        }
        // What comes next: during the countdown, this player's piece and role for the coming puzzle
        betweenNext.setVisible(countdown);
        if (countdown) setBadge(betweenNext, me, true);
        betweenCountdown.setVisible(countdown);
        boolean waiting = Duel.RESULT.equals(st.phase);
        betweenWait.setVisible(waiting);
        banner(betweenWait, false);
        if (waiting) {
            String other = st.names[1 - me];
            String wait;
            if (st.gapMode == Duel.GAP_ONE_NEXT) wait = "Either player can press Next puzzle.";
            else if (st.next[me]) wait = "Waiting for " + other + " to press Next puzzle\u2026";
            else wait = st.next[1 - me] ? other + " is ready." : "Both players press Next puzzle.";
            betweenWait.setText(wait + (st.gapSec > 0 ? " Then a " + st.gapSec + "-second countdown." : ""));
        }
        // Either player can review: the last puzzle between puzzles, any of them at the end
        analyzeButton.setVisible(!over && last != null && last.start >= 0);
        analyzeIndexes.clear();
        analyzePick.removeAllItems();
        if (over) {
            for (int i = 0; i < st.results.size(); i++) {
                Duel.Result r = st.results.get(i);
                if (r.start < 0) continue;
                analyzeIndexes.add(i);
                analyzePick.addItem("Puzzle " + (i + 1) + ": " + st.names[r.attacker] + " attacked, win in " + r.n);
            }
        }
        analyzeOverRow.setVisible(over && !analyzeIndexes.isEmpty());
    }

    /** A highlighted notice (pale yellow box, bold) instead of a sound; off returns the label to plain text. */
    private static void banner(JLabel label, boolean on) {
        label.setOpaque(on);
        label.setBackground(new Color(255, 240, 190));
        label.setFont(on ? GameGUI.BOLD_FONT : GameGUI.BODY_FONT);
        label.setBorder(on ? BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(new Color(220, 180, 80)),
                new EmptyBorder(6, 10, 6, 10)) : null);
    }

    private static void setWrappedCenter(JLabel label, String text) {
        label.setText("<html><div style='width:340px;text-align:center'>" + text.replace("&", "&amp;").replace("<", "&lt;") + "</div></html>");
    }

    private void analyzeLast() {
        if (st == null || st.results.isEmpty()) return;
        int i = st.results.size() - 1;
        if (st.results.get(i).start >= 0) analysis.open(i, st.results.get(i));
    }

    private void analyzePicked() {
        int k = analyzePick.getSelectedIndex();
        if (k >= 0 && k < analyzeIndexes.size()) analysis.open(analyzeIndexes.get(k), st.results.get(analyzeIndexes.get(k)));
    }

    private void updateResults() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < st.results.size(); i++) {
            Duel.Result r = st.results.get(i);
            sb.append(i + 1).append(". ").append(st.names[r.attacker]).append(" attacked with ").append((r.symbol ^ (st.swapped(r) ? 1 : 0)) == 0 ? "X" : "O")
                    .append(" (win in ").append(r.n).append(r.size == 5 ? " on 5x5" : "").append("): ")
                    .append(r.attackerWon ? (r.points == 1 ? "scored. " : "scored " + r.points + ". ") : "held. ").append(r.reason).append('\n');
        }
        if (st.results.isEmpty()) sb.append("No minigames finished yet.");
        if (!sb.toString().equals(resultsArea.getText())) resultsArea.setText(sb.toString());
    }

    /** Clocks and countdowns, recomputed 10 times a second from the last state. */
    private void updateClocks() {
        if (st == null || Duel.LOBBY.equals(st.phase)) return;
        long since = System.currentTimeMillis() - stAt;
        for (int p = 0; p < 2; p++) {
            long ms = st.clockMs[p] - (st.running == p ? since : 0);
            boolean on = !Duel.OVER.equals(st.phase);
            clockNames[p].setText(st.names[p] + (on ? " (" + sym(p) + ")" : "") + (p == st.attacker && on ? "  attacking" : ""));
            clockTimes[p].setText(Duel.OVER.equals(st.phase) ? "" : Duel.clockText(ms));
            boolean run = st.running == p;
            clockPanels[p].setBackground(run ? (ms < 10000 ? new Color(250, 222, 218) : new Color(222, 236, 252)) : new Color(236, 233, 226));
            clockPanels[p].setOpaque(true);
            clockTimes[p].setForeground(run ? (ms < 10000 ? BAD : ACCENT) : MUTED);
        }
        long cd = Math.max(0, st.countdownMs - since);
        int secs = (int) Math.ceil(cd / 1000.0);
        String cdText = Duel.COUNTDOWN.equals(st.phase) ? "Starts in " + Math.max(1, secs) : " ";
        if (!cdText.equals(betweenCountdown.getText())) betweenCountdown.setText(cdText);
        String status;
        Color c = Color.DARK_GRAY;
        switch (st.phase) {
            case Duel.COUNTDOWN:
                status = (st.message.isEmpty() ? "" : st.message + "  ")
                        + "Next: " + (st.attacker == me ? "you attack" : st.names[st.attacker] + " attacks") + " with "
                        + sym(st.attacker) + ", win in " + st.n + (st.size == 5 ? " on 5x5" : "") + ". Starting in " + Math.max(1, secs) + "\u2026";
                c = ACCENT;
                break;
            case Duel.PLAY:
                boolean myTurn = vw().r.turn(st.board) == st.symbolOf(me);
                status = myTurn ? "Your move." : st.names[1 - me] + " is thinking\u2026";
                c = myTurn ? GOOD : Color.DARK_GRAY;
                break;
            case Duel.RESULT: {
                String other = st.names[1 - me];
                String wait;
                if (st.gapMode == Duel.GAP_ONE_NEXT) {
                    wait = "Either player can press Next puzzle to continue.";
                } else if (st.next[me]) {
                    wait = "Waiting for " + other + " to press Next puzzle.";
                } else {
                    wait = st.next[1 - me] ? other + " is ready: press Next puzzle to continue."
                            : "Both players press Next puzzle to continue.";
                }
                String timer = st.gapSec > 0 ? " Then a " + st.gapSec + "-second timer runs." : "";
                status = st.message + "  " + wait + timer;
                c = st.results.isEmpty() ? ACCENT : (st.results.get(st.results.size() - 1).attacker == me
                        ? (st.results.get(st.results.size() - 1).attackerWon ? GOOD : BAD)
                        : (st.results.get(st.results.size() - 1).attackerWon ? BAD : GOOD));
                break;
            }
            default:
                status = st.message;
                c = st.winner == me ? GOOD : st.winner == 2 ? ACCENT : BAD;
        }
        if (!status.equals(statusLabelText)) {
            statusLabelText = status;
            GameGUI.setWrapped(statusLabel, status, c);
        }
    }

    private String statusLabelText = "";

    // =====================================================================
    // Review sidebar: look back at a lost puzzle
    // =====================================================================

    /**
     * One finished minigame as export text (without the file's first lines): who attacked, the result, the
     * starting position and every move, with X and O as they were shown here (the Symbols setting).
     */
    String minigameText(int i, Duel.Result r) {
        Rules rr = view(r.size).r;
        boolean sw = st.swapped(r);
        int shownSym = r.symbol ^ (sw ? 1 : 0);
        StringBuilder sb = new StringBuilder();
        sb.append("Players: ").append(st.names[0]).append(" (host) and ").append(st.names[1]).append('\n');
        sb.append("Minigame: ").append(i + 1).append(" of ").append(st.total).append('\n');
        sb.append("Attacker: ").append(st.names[r.attacker]).append(" (").append(shownSym == 0 ? "X" : "O").append("), win in ")
                .append(r.n).append(r.n == 1 ? " move" : " moves").append(r.points != 1 ? ", worth " + r.points + " points" : "").append('\n');
        sb.append("Result: ").append(r.attackerWon ? st.names[r.attacker] + " scored" : st.names[1 - r.attacker] + " held")
                .append(". ").append(r.reason).append('\n');
        sb.append(Exports.position(rr, GameGUI.shownOf(rr, r.start, sw), rr.turn(r.start) ^ (sw ? 1 : 0)));
        sb.append("Saved: whole history\n");
        int[][] moves = r.moveList();
        if (moves.length > 0) {
            sb.append("Moves:\n");
            long b = r.start;
            for (int k = 0; k < moves.length; k++) {
                sb.append(Exports.moveLine(rr, 0, false, k + 1, rr.turn(b) ^ (sw ? 1 : 0), moves[k][0], moves[k][1], false));
                b = rr.apply(b, moves[k][0], moves[k][1]);
            }
        }
        return sb.toString();
    }

    /** The whole match: players, settings, the result, then every minigame. Import opens one of them in the Analyzer. */
    void exportMatch() {
        if (st == null || st.results.isEmpty()) return;
        StringBuilder sb = new StringBuilder(Exports.MAGIC + "\nType: duel match\n");
        sb.append("Players: ").append(st.names[0]).append(" (host) and ").append(st.names[1]).append('\n');
        sb.append("Score: ").append(st.names[0]).append(' ').append(st.scores[0]).append(", ").append(st.names[1]).append(' ')
                .append(st.scores[1]).append(st.winner == 2 ? " (a draw)" : st.winner >= 0 ? " (" + st.names[st.winner] + " wins)" : "").append('\n');
        sb.append("Puzzle lengths: ").append(st.list).append('\n');
        if (!st.points.trim().isEmpty()) sb.append("Points: ").append(st.points).append('\n');
        sb.append("Time: ").append(st.names[0]).append(' ').append(st.baseSec[0]).append("+").append(st.incSec[0]).append(" s, ")
                .append(st.names[1]).append(' ').append(st.baseSec[1]).append("+").append(st.incSec[1]).append(" s\n");
        if (st.penalty[0] > 0 || st.penalty[1] > 0) sb.append("Penalties: ").append(st.names[0]).append(" +").append(st.penalty[0])
                .append(", ").append(st.names[1]).append(" +").append(st.penalty[1]).append('\n');
        for (int i = 0; i < st.results.size(); i++) {
            Duel.Result r = st.results.get(i);
            sb.append("\nMinigame ").append(i + 1).append(" of ").append(st.total).append(": ").append(st.names[r.attacker])
                    .append(" attacks, win in ").append(r.n).append(r.size == 5 ? " (5x5)" : "").append(" \u2014 ")
                    .append(r.attackerWon ? "scored" : "held").append('\n');
            sb.append("Board: ").append(r.size).append('x').append(r.size).append('\n');
            sb.append(minigameText(i, r));
        }
        gui.saveText(this, "duel-match.txt", sb.toString());
    }

    /**
     * An analysis board for a finished puzzle. It opens at the final position and remembers every move from the
     * puzzle's start, so the back arrows step all the way back. Trying other moves is allowed; "Back to the
     * puzzle's moves" restores the real game. Scores come from the solved game, as in the Analyzer.
     */
    class AnalysisSidebar extends JPanel {
        final GameGUI.BoardPanel board = gui.new BoardPanel();
        final JLabel title = new JLabel(" ");
        final JLabel evalLabel = new JLabel(" ");
        final DefaultListModel<String> lineModel = new DefaultListModel<>();
        final JList<String> lineList = new JList<>(lineModel);
        final DefaultTableModel movesModel = new DefaultTableModel(new Object[]{"Move", "Result"}, 0) {
            @Override
            public boolean isCellEditable(int r, int c) {
                return false;
            }
        };
        final JTable movesTable = new JTable(movesModel);
        private final List<Color> moveColors = new ArrayList<>();
        private final List<Long> moveNext = new ArrayList<>();
        final JButton backToGame = GameGUI.button("Back to the puzzle's moves", this::backToGame);
        private List<Long> game = new ArrayList<>();      // positions from the puzzle's start to its end
        private boolean swap;                             // shown with X and O swapped, as the puzzle was played
        private List<Long> line = new ArrayList<>();      // what is being looked at (the game, or a tried line)
        private GameGUI.View sv;                          // the board this puzzle was played on
        /** The minigame on show, for exporting it. */
        Duel.Result shownResult;
        int shownIndex;
        int index;
        private boolean listUpdating;

        AnalysisSidebar() {
            super(new BorderLayout(0, 6));
            setBackground(new Color(243, 240, 233));
            setBorder(new EmptyBorder(10, 12, 10, 8));
            setPreferredSize(new Dimension(340, 10));

            JPanel top = new JPanel(new BorderLayout(6, 0));
            top.setOpaque(false);
            title.setFont(GameGUI.BOLD_FONT);
            title.setForeground(ACCENT);
            top.add(title, BorderLayout.CENTER);
            JPanel topButtons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
            topButtons.setOpaque(false);
            topButtons.add(GameGUI.button("Export\u2026", () -> {
                if (shownResult != null) gui.saveText(this, "duel-puzzle-" + (shownIndex + 1) + ".txt",
                        Exports.header("duel minigame", shownResult.size) + minigameText(shownIndex, shownResult));
            }));
            topButtons.add(GameGUI.button("Close", this::close));
            top.add(topButtons, BorderLayout.EAST);
            add(top, BorderLayout.NORTH);

            JPanel middle = new JPanel(new BorderLayout(0, 4));
            middle.setOpaque(false);
            board.setPreferredSize(new Dimension(300, 300));
            board.setController(new GameGUI.BoardController() {
                @Override
                public boolean canPick(int square) {
                    long b = current();
                    return sv.gameOverText(b, false) == null && sv.ownerOf(b, square) == sv.r.turn(b);
                }

                @Override
                public Set<Integer> targets(int square) {
                    return sv.legalTargets(current(), square);
                }

                @Override
                public void moved(int from, int to) {
                    tryMove(sv.r.apply(current(), from, to));
                }
            });
            middle.add(board, BorderLayout.CENTER);
            JPanel nav = new JPanel(new FlowLayout(FlowLayout.CENTER, 4, 2));
            nav.setOpaque(false);
            nav.add(GameGUI.button("|<", () -> go(0)));
            nav.add(GameGUI.button("<", () -> go(index - 1)));
            nav.add(GameGUI.button(">", () -> go(index + 1)));
            nav.add(GameGUI.button(">|", () -> go(line.size() - 1)));
            JPanel under = new JPanel(new BorderLayout(0, 2));
            under.setOpaque(false);
            under.add(nav, BorderLayout.NORTH);
            evalLabel.setFont(GameGUI.BODY_FONT);
            under.add(evalLabel, BorderLayout.CENTER);
            middle.add(under, BorderLayout.SOUTH);
            add(middle, BorderLayout.CENTER);

            lineList.setFont(GameGUI.MONO_FONT);
            lineList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            lineList.addListSelectionListener(e -> {
                if (!listUpdating && !e.getValueIsAdjusting() && lineList.getSelectedIndex() >= 0) go(lineList.getSelectedIndex());
            });
            movesTable.setFont(GameGUI.BODY_FONT);
            movesTable.setRowHeight(20);
            movesTable.setTableHeader(null);
            movesTable.setShowGrid(false);
            movesTable.setIntercellSpacing(new Dimension(0, 0));
            movesTable.setToolTipText("Double-click a move to try it.");
            movesTable.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
                @Override
                public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean focus, int row, int col) {
                    Component c = super.getTableCellRendererComponent(t, v, sel, false, row, col);
                    if (!sel) c.setForeground(col == 1 && row < moveColors.size() ? moveColors.get(row) : Color.DARK_GRAY);
                    return c;
                }
            });
            movesTable.addMouseListener(new java.awt.event.MouseAdapter() {
                @Override
                public void mouseClicked(java.awt.event.MouseEvent e) {
                    int row = movesTable.rowAtPoint(e.getPoint());
                    if (e.getClickCount() == 2 && row >= 0 && row < moveNext.size()) tryMove(moveNext.get(row));
                }
            });
            JScrollPane lineScroll = new JScrollPane(lineList);
            JScrollPane movesScroll = new JScrollPane(movesTable);
            for (JScrollPane sp : new JScrollPane[]{lineScroll, movesScroll}) {
                sp.setBorder(BorderFactory.createEmptyBorder());
                sp.getViewport().setBackground(Color.WHITE);
                sp.setPreferredSize(new Dimension(300, 105));
            }
            JPanel bottom = new JPanel();
            bottom.setOpaque(false);
            bottom.setLayout(new BoxLayout(bottom, BoxLayout.Y_AXIS));
            for (JComponent c : new JComponent[]{GameGUI.section("Moves played", lineScroll),
                    GameGUI.section("Moves from here (best first)", movesScroll), backToGame}) {
                c.setAlignmentX(LEFT_ALIGNMENT);
                bottom.add(c);
            }
            add(bottom, BorderLayout.SOUTH);
        }

        long current() {
            return line.get(index);
        }

        /** Shows a finished puzzle, starting at its final position. */
        void open(int resultIndex, Duel.Result r) {
            sv = view(r.size);
            board.view = sv;
            shownResult = r;
            shownIndex = resultIndex;
            game = new ArrayList<>();
            long b = r.start;
            game.add(b);
            for (int[] m : r.moveList()) {
                b = sv.r.apply(b, m[0], m[1]);
                game.add(b);
            }
            line = new ArrayList<>(game);
            index = line.size() - 1;
            swap = st.swapped(r);
            board.swapSymbols = swap;
            title.setText("<html>Puzzle " + (resultIndex + 1) + ": " + st.names[r.attacker] + " attacked with "
                    + ((r.symbol ^ (swap ? 1 : 0)) == 0 ? "X" : "O") + ", win in " + r.n + (r.size == 5 ? " (5x5)" : "") + "</html>");
            setVisible(true);
            refresh();
            if (getParent() != null) getParent().revalidate();
        }

        void close() {
            if (!isVisible()) return;
            setVisible(false);
            if (getParent() != null) getParent().revalidate();
        }

        private void go(int i) {
            if (line.isEmpty()) return;
            index = Math.max(0, Math.min(line.size() - 1, i));
            refresh();
        }

        /** Tries a move from the current position: anything after it in the line is replaced. */
        private void tryMove(long next) {
            while (line.size() > index + 1) line.remove(line.size() - 1);
            line.add(next);
            index++;
            refresh();
        }

        private void backToGame() {
            line = new ArrayList<>(game);
            index = line.size() - 1;
            refresh();
        }

        /** How many positions from the start of the line are still the real game's. */
        private int sharedWithGame() {
            int k = 0;
            while (k < line.size() && k < game.size() && line.get(k).equals(game.get(k))) k++;
            return k;
        }

        private void refresh() {
            long b = current();
            board.setBoard(b);
            board.lastMove = index > 0 ? sv.r.moveBetween(line.get(index - 1), b) : null;
            board.winLine = sv.winningSquares(b);
            List<GameGUI.MoveEval> evals = sv.evaluateMoves(b);
            board.arrow = evals.isEmpty() ? null : new int[]{evals.get(0).from, evals.get(0).to};
            int shared = sharedWithGame();
            String where = index == 0 ? "Start of the puzzle" : index < shared ? "After move " + index + " of " + (game.size() - 1)
                    : "Trying your own moves";
            evalLabel.setForeground(sv.resultColor(b, swap));
            evalLabel.setText("<html><div style='width:290px'>" + where + ". " + sv.resultText(b, swap) + "</div></html>");

            listUpdating = true;
            lineModel.clear();
            lineModel.addElement("Start");
            for (int k = 1; k < line.size(); k++) {
                lineModel.addElement(String.format("%2d. ", k) + sv.moveText(line.get(k - 1), line.get(k), swap) + (k >= shared ? "  (tried)" : ""));
            }
            lineList.setSelectedIndex(index);
            lineList.ensureIndexIsVisible(index);
            listUpdating = false;

            movesModel.setRowCount(0);
            moveColors.clear();
            moveNext.clear();
            for (GameGUI.MoveEval e : evals) {
                movesModel.addRow(new Object[]{sv.moveText(b, e.next, swap), e.resultLabel()});
                moveColors.add(e.color());
                moveNext.add(e.next);
            }
            backToGame.setVisible(!line.equals(game));
            board.repaint();
            revalidate();
        }
    }
}
