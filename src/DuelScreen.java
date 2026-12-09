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

    // ---- guest side ----
    private Duel.Connection hostConn;

    // ---- latest state and when it arrived (so clocks can keep counting between updates) ----
    Duel.State st;
    private long stAt;
    private boolean updating;
    private int shownBoard = -2;

    // ---- start card ----
    final JTextField nameField = new JTextField(14);
    final DefaultListModel<Duel.Found> foundModel = new DefaultListModel<>();
    final JList<Duel.Found> foundList = new JList<>(foundModel);
    final JTextField addressField = new JTextField(16);
    final JLabel startStatus = GameGUI.wrapLabel(GameGUI.BODY_FONT);
    private final JButton refreshButton = GameGUI.button("Look again", this::refreshFound);

    // ---- lobby card ----
    final JLabel playersLabel = GameGUI.wrapLabel(GameGUI.BIG_FONT);
    final JLabel addressLabel = GameGUI.wrapLabel(GameGUI.SMALL_FONT);
    final JTextField lobbyNameField = new JTextField(14);
    final JSpinner[] baseSpin = {new JSpinner(new SpinnerNumberModel(30, 1, 3600, 5)), new JSpinner(new SpinnerNumberModel(30, 1, 3600, 5))};
    final JSpinner[] incSpin = {new JSpinner(new SpinnerNumberModel(0, 0, 600, 1)), new JSpinner(new SpinnerNumberModel(0, 0, 600, 1))};
    final JComboBox<String> gapBox = new JComboBox<>(Duel.GAP_NAMES);
    final JSpinner gapSpin = new JSpinner(new SpinnerNumberModel(3, 0, Duel.MAX_GAP_SEC, 1));
    final JLabel[] timeLabels = {new JLabel(), new JLabel()};
    final JSpinner[] penSpin = {new JSpinner(new SpinnerNumberModel(0, 0, Duel.MAX_PENALTY, 1)),
            new JSpinner(new SpinnerNumberModel(0, 0, Duel.MAX_PENALTY, 1))};
    final JLabel[] penLabels = {new JLabel(), new JLabel()};
    final JLabel penaltyInfo = GameGUI.wrapLabel(GameGUI.SMALL_FONT);
    final JTextField listField = new JTextField(20);
    final JLabel listInfo = new JLabel(" ");
    final JButton agreeButton = GameGUI.button("Agree and start", this::toggleAgree);
    final JLabel agreeStatus = GameGUI.wrapLabel(GameGUI.BODY_FONT);
    final JLabel lobbyMessage = GameGUI.wrapLabel(GameGUI.BODY_FONT);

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
    final JButton rematchButton = GameGUI.button("Back to lobby for a rematch", () -> intent("LOBBY"));
    final JButton nextButton = GameGUI.button("Next puzzle", () -> intent("NEXT"));

    public DuelScreen(GameGUI gui, Boards boards, JComponent header) {
        super(new BorderLayout());
        this.gui = gui;
        this.boards = boards;
        setBackground(BG);
        add(header, BorderLayout.NORTH);
        cardPanel.setOpaque(false);
        cardPanel.add(buildStart(), "start");
        cardPanel.add(buildLobby(), "lobby");
        cardPanel.add(buildPlay(), "play");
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
        box.setPreferredSize(new Dimension(560, 560));

        JLabel rules = new JLabel("<html><div style='width:420px'>Two players on two devices take turns attacking and "
                + "defending puzzles. The attacker gets the winning side and must win within the puzzle's number of moves; "
                + "the defender gets the losing side and can see the engine. A win as attacker scores a point.</div></html>");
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
        JLabel xoNote = new JLabel("<html><div style='width:470px'>Who plays X and who plays O is drawn at random at the start "
                + "of every minigame. In an 11-move minigame the attacker always plays X (only X has 11-move puzzles).</div></html>");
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

        JPanel listRow = row();
        listRow.add(new JLabel("Puzzle lengths (moves to win), separated by commas:"));
        listField.addActionListener(e -> sendList());
        listField.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                sendList();
            }
        });
        listField.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) {
                showListInfo();
            }

            public void removeUpdate(javax.swing.event.DocumentEvent e) {
                showListInfo();
            }

            public void changedUpdate(javax.swing.event.DocumentEvent e) {
                showListInfo();
            }
        });
        listRow.add(listField);
        add(box, listRow);
        listInfo.setFont(GameGUI.SMALL_FONT);
        add(box, listInfo);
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
                return boards.getTurn(st.board) == mySymbol && gui.ownerOf(st.board, square) == mySymbol;
            }

            @Override
            public Set<Integer> targets(int square) {
                return gui.legalTargets(st.board, square);
            }

            @Override
            public void moved(int from, int to) {
                intent("MOVE", "" + from, "" + to);
            }
        });
        panel.add(boardPanel, BorderLayout.CENTER);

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
        nextButton.setFont(GameGUI.BOLD_FONT);
        buttons.add(nextButton);
        buttons.add(rematchButton);
        buttons.add(GameGUI.button("Leave", this::leave));
        add(side, buttons);
        panel.add(side, BorderLayout.EAST);
        return panel;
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
        match = new Duel.Match(boards, myName(), new Random());
        responder = new Duel.DiscoveryResponder(match.s.names[0], server.port());
        server.acceptLoop(socket -> SwingUtilities.invokeLater(() -> guestArrived(socket)));
        List<String> addrs = Duel.localAddresses();
        String port = server.port() == Duel.TCP_PORT ? "" : ":" + server.port();
        StringBuilder a = new StringBuilder("Others can find this game on your network");
        if (!addrs.isEmpty()) {
            a.append(", or join by typing ").append(addrs.get(0)).append(port);
            for (int i = 1; i < addrs.size(); i++) a.append(" or ").append(addrs.get(i)).append(port);
        }
        a.append(". Over the internet: forward TCP port ").append(server.port())
                .append(" on your router to this computer, or use a tool like Tailscale and give them that address.");
        addressLabel.setText("<html><div style='width:470px'>" + a + "</div></html>");
        publish();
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

    private void backToStart(String message) {
        role = Role.NONE;
        st = null;
        shownBoard = -2;
        shownEngineKey = "";
        startStatus.setText(message);
        cards.show(cardPanel, "start");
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
            boolean changed = !phase.equals(match.s.phase) || index != match.s.index;
            boolean timed = !Duel.LOBBY.equals(match.s.phase) && !Duel.OVER.equals(match.s.phase);
            if (changed || (timed && now - lastBroadcast >= 500)) publish();   // regular clock sync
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
        intent("AGREE", st.agreed[me] ? "0" : "1");
    }

    private void sendList() {
        if (updating || st == null || !Duel.LOBBY.equals(st.phase)) return;
        String text = listField.getText().trim();
        if (text.equals(st.list)) return;
        try {
            Duel.parseList(text);
            intent("SET", "list", text);
        } catch (IllegalArgumentException e) {
            showListInfo();
        }
    }

    private void showListInfo() {
        try {
            int[] list = Duel.parseList(listField.getText());
            listInfo.setForeground(MUTED);
            listInfo.setText(list.length + (list.length == 1 ? " length" : " lengths") + ", each played twice: "
                    + 2 * list.length + " minigames. Press Enter to apply.");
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
        StringBuilder sb = new StringBuilder("With the penalties (lengths are capped at " + Duel.MAX_N + "): ");
        for (int p = 0; p < 2; p++) {
            sb.append(p == 0 ? n0 : n1).append(" attacks ");
            for (int i = 0; i < list.length; i++) {
                if (i > 0) sb.append(", ");
                sb.append(Duel.attackLength(list[i], st.penalty[p]));
            }
            sb.append(p == 0 ? ". " : ".");
        }
        penaltyInfo.setText("<html><div style='width:470px'>" + sb + "</div></html>");
    }

    private void flash(String message) {
        if (st != null && Duel.LOBBY.equals(st.phase)) {
            lobbyMessage.setForeground(BAD);
            lobbyMessage.setText(message);
        } else {
            statusLabel.setForeground(BAD);
            statusLabel.setText(message);
        }
    }

    /** Shows a state from the host (or from our own Match when hosting). */
    void show(Duel.State s) {
        st = s;
        stAt = System.currentTimeMillis();
        if (Duel.LOBBY.equals(s.phase)) {
            showLobby();
            cards.show(cardPanel, "lobby");
        } else {
            showPlay();
            cards.show(cardPanel, "play");
        }
    }

    private String who(int player) {
        return player == me ? st.names[player] + " (you)" : st.names[player];
    }

    private String sym(int player) {
        return st.symbolOf(player) == 0 ? "X" : "O";
    }

    private void showLobby() {
        updating = true;
        boolean guest = st.guestConnected;
        playersLabel.setText(guest ? who(0) + " vs " + who(1) : "Waiting for someone to join\u2026");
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
        if (!listField.isFocusOwner() || listField.getText().trim().isEmpty()) listField.setText(st.list);
        showListInfo();
        agreeButton.setEnabled(guest);
        agreeButton.setText(st.agreed[me] ? "Cancel agreement" : "Agree and start");
        String other = guest ? st.names[1 - me] : "The other player";
        String a = !guest ? "The match can start once someone joins and you both agree."
                : (st.agreed[me] ? "\u2713 You agreed. " : "You haven't agreed yet. ")
                + (st.agreed[1 - me] ? "\u2713 " + other + " agreed." : other + " hasn't agreed yet.")
                + " Changing any setting cancels both agreements.";
        agreeStatus.setText("<html><div style='width:470px'>" + a + "</div></html>");
        lobbyMessage.setForeground(MUTED);
        lobbyMessage.setText(st.message.isEmpty() ? " " : st.message);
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
                    + (st.baseN + pen > Duel.MAX_N ? ", capped at " + Duel.MAX_N : "") + ")";
            minigameLabel.setText("Minigame " + (st.index + 1) + " of " + st.total + "  \u00b7  win in " + st.n + penText);
            String r = a == me ? "You attack with " + sym(me) + ": win within " + st.n + (st.n == 1 ? " move." : " moves.")
                    : "You defend with " + sym(me) + ": " + st.names[a] + " has to win within " + st.n + (st.n == 1 ? " move." : " moves.");
            GameGUI.setWrapped(roleLabel, r, Color.DARK_GRAY);
            movesLeftLabel.setText(st.movesLeft + (st.movesLeft == 1 ? " move left" : " moves left"));
            movesLeftLabel.setForeground(ACCENT);
        }
        rematchButton.setVisible(over);
        // Next puzzle: only while waiting between minigames, and only until this player has pressed it
        nextButton.setVisible(Duel.RESULT.equals(st.phase));
        nextButton.setEnabled(Duel.RESULT.equals(st.phase) && !st.next[me]);

        // Board: only reset it when the position changes, so a half-made move isn't lost on a clock update
        if (st.board != shownBoard) {
            boardPanel.setBoard(st.board);
            shownBoard = st.board;
        }
        boardPanel.lastMove = st.lastFrom >= 0 ? new int[]{st.lastFrom, st.lastTo} : null;
        boardPanel.winLine = st.board >= 0 ? gui.winningSquares(st.board) : Collections.emptySet();

        // Engine: only the defender sees it
        boolean showEngine = !over && d == me && st.board >= 0 && !Duel.COUNTDOWN.equals(st.phase);
        enginePanel.setVisible(showEngine);
        String engineKey = showEngine + "/" + st.board + "/" + st.phase + "/" + st.movesLeft;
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
            int toMove = boards.getTurn(st.board);
            List<GameGUI.MoveEval> evals = gui.evaluateMoves(st.board);
            for (GameGUI.MoveEval e : evals) {
                engineModel.addRow(new Object[]{gui.moveText(st.board, e.next), e.resultLabel()});
                engineColors.add(e.color());
            }
            int need = (boards.getDistance(st.board) + 1) / 2;
            String side = toMove == st.symbolOf(me) ? "Your moves, best first. " : st.names[a] + "'s moves, best first. ";
            engineInfo.setText("<html><div style='width:300px'>" + side + (gui.gameOverText(st.board) == null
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

    private void updateResults() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < st.results.size(); i++) {
            Duel.Result r = st.results.get(i);
            sb.append(i + 1).append(". ").append(st.names[r.attacker]).append(" attacked with ").append(r.symbol == 0 ? "X" : "O")
                    .append(" (win in ").append(r.n).append("): ")
                    .append(r.attackerWon ? "scored. " : "held. ").append(r.reason).append('\n');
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
        String status;
        Color c = Color.DARK_GRAY;
        switch (st.phase) {
            case Duel.COUNTDOWN:
                status = (st.message.isEmpty() ? "" : st.message + "  ")
                        + "Next: " + (st.attacker == me ? "you attack" : st.names[st.attacker] + " attacks") + " with "
                        + sym(st.attacker) + ", win in " + st.n + ". Starting in " + Math.max(1, secs) + "\u2026";
                c = ACCENT;
                break;
            case Duel.PLAY:
                boolean myTurn = boards.getTurn(st.board) == st.symbolOf(me);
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
}
