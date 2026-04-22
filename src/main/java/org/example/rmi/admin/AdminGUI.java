package org.example.rmi.admin;

import org.example.rmi.common.RmiAuthClient;

import javax.swing.*;
import javax.swing.border.*;
import javax.swing.table.*;
import java.awt.*;
import java.awt.event.*;
import java.util.List;
import java.util.Map;

/**
 * Interface graphique d'administration RMI.
 * Fonctionnalités :
 *  - Ajouter / Modifier / Supprimer des utilisateurs
 *  - Tester l'authentification (4 scénarios visuels)
 *  - Journal colorisé en temps réel
 */
public class AdminGUI extends JFrame {

    // ── Palette ───────────────────────────────────────────────────
    static final Color BG      = new Color(13,  17,  23);
    static final Color PANEL   = new Color(22,  27,  34);
    static final Color CARD    = new Color(28,  35,  46);
    static final Color BORDER  = new Color(48,  54,  61);
    static final Color ACCENT  = new Color(88, 166, 255);
    static final Color OK_COL  = new Color(35, 197, 124);
    static final Color ERR_COL = new Color(248, 81,  73);
    static final Color WARN    = new Color(227, 179,  65);
    static final Color FG      = new Color(201, 209, 217);
    static final Color FG_DIM  = new Color(110, 118, 129);
    static final Font  UI_B    = new Font("Segoe UI", Font.BOLD,  13);
    static final Font  UI      = new Font("Segoe UI", Font.PLAIN, 13);
    static final Font  SMALL   = new Font("Segoe UI", Font.BOLD,  10);
    static final Font  MONO    = new Font("Consolas",  Font.PLAIN, 13);

    // ── État ──────────────────────────────────────────────────────
    private RmiAuthClient client;
    private boolean       connected = false;

    // ── Widgets connexion ─────────────────────────────────────────
    private JTextField  tfHost, tfPort;
    private JButton     btnConnect, btnRefresh;
    private JLabel      lbStatus, lbStatusDot;

    // ── Widgets table ─────────────────────────────────────────────
    private JTable            table;
    private DefaultTableModel tableModel;
    private JLabel            lbUserCount;

    // ── Widgets formulaire gestion ────────────────────────────────
    private JTextField tfUsername, tfPassword, tfEmail;
    private JButton    btnAdd, btnUpdate, btnDelete;

    // ── Widgets test authentification ─────────────────────────────
    private JTextField tfTestUser, tfTestPass;
    private JButton    btnTest;
    private JLabel     lbTestResult;
    private JPanel     pTestResult;

    // ── Journal ───────────────────────────────────────────────────
    private JTextArea logArea;

    // ══════════════════════════════════════════════════════════════
    public AdminGUI() {
        super("Administration RMI — Gestion des Utilisateurs");
        buildUI();
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setSize(1050, 750);
        setLocationRelativeTo(null);
        setVisible(true);
        log("Interface prête. Configurez l'hôte/port puis cliquez Connexion.", FG_DIM);
    }

    // ══════════════════════════════════════════════════════════════
    //  Construction UI
    // ══════════════════════════════════════════════════════════════
    private void buildUI() {
        getContentPane().setBackground(BG);
        setLayout(new BorderLayout(0, 0));
        add(buildTopBar(),    BorderLayout.NORTH);
        add(buildCenter(),    BorderLayout.CENTER);
        add(buildStatusBar(), BorderLayout.SOUTH);
    }

    // ── Barre supérieure ──────────────────────────────────────────
    private JPanel buildTopBar() {
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 10));
        bar.setBackground(PANEL);
        bar.setBorder(BorderFactory.createMatteBorder(0,0,1,0,BORDER));
        bar.setPreferredSize(new Dimension(0, 58));

        JLabel ico = new JLabel("🔐");
        ico.setFont(new Font("Segoe UI Emoji", Font.PLAIN, 20));
        JLabel ttl = new JLabel("Admin RMI");
        ttl.setFont(new Font("Segoe UI", Font.BOLD, 16));
        ttl.setForeground(FG);

        tfHost = smallField("localhost", 110);
        tfPort = smallField("1099",      55);

        btnConnect = btn("⚡ Connexion",  new Color(20,50,90), ACCENT);
        btnRefresh = btn("↻ Actualiser", BORDER,              FG_DIM);
        btnRefresh.setEnabled(false);
        btnConnect.addActionListener(e -> connectToServer());
        btnRefresh.addActionListener(e -> refreshTable());

        bar.add(ico); bar.add(ttl);
        bar.add(Box.createHorizontalStrut(16));
        bar.add(lbl("Hôte:")); bar.add(tfHost);
        bar.add(lbl("Port:")); bar.add(tfPort);
        bar.add(btnConnect);   bar.add(btnRefresh);
        return bar;
    }

    // ── Zone centrale ─────────────────────────────────────────────
    private JPanel buildCenter() {
        JPanel center = new JPanel(new BorderLayout(10, 10));
        center.setBackground(BG);
        center.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));

        // Colonne gauche : table + formulaire + test auth
        JPanel left = new JPanel(new BorderLayout(0, 10));
        left.setOpaque(false);
        left.add(buildTablePanel(), BorderLayout.CENTER);

        JPanel bottom = new JPanel(new GridLayout(1, 2, 10, 0));
        bottom.setOpaque(false);
        bottom.add(buildFormPanel());
        bottom.add(buildTestPanel());   // ← panneau test authentification
        left.add(bottom, BorderLayout.SOUTH);

        // Colonne droite : journal
        JPanel right = buildLogPanel();
        right.setPreferredSize(new Dimension(260, 0));

        center.add(left,  BorderLayout.CENTER);
        center.add(right, BorderLayout.EAST);
        return center;
    }

    // ── Table utilisateurs ────────────────────────────────────────
    private JPanel buildTablePanel() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(CARD);
        p.setBorder(BorderFactory.createLineBorder(BORDER, 1));

        JPanel hdr = new JPanel(new BorderLayout());
        hdr.setBackground(new Color(18,24,32));
        hdr.setBorder(BorderFactory.createEmptyBorder(7,14,7,14));
        JLabel lt = new JLabel("▸  UTILISATEURS ENREGISTRÉS");
        lt.setFont(SMALL); lt.setForeground(FG_DIM);
        lbUserCount = new JLabel("0 utilisateur(s)");
        lbUserCount.setFont(SMALL); lbUserCount.setForeground(ACCENT);
        hdr.add(lt, BorderLayout.WEST);
        hdr.add(lbUserCount, BorderLayout.EAST);

        tableModel = new DefaultTableModel(
                new String[]{"Nom d'utilisateur", "Email", "Créé le"}, 0) {
            public boolean isCellEditable(int r, int c) { return false; }
        };
        table = new JTable(tableModel);
        styleTable();
        table.getSelectionModel().addListSelectionListener(e -> {
            int row = table.getSelectedRow();
            if (row >= 0) {
                tfUsername.setText((String) tableModel.getValueAt(row, 0));
                tfEmail   .setText((String) tableModel.getValueAt(row, 1));
                tfPassword.setText("");
            }
        });

        JScrollPane sc = new JScrollPane(table);
        sc.setBorder(BorderFactory.createEmptyBorder());
        sc.getViewport().setBackground(CARD);
        styleScrollBar(sc.getVerticalScrollBar());

        p.add(hdr, BorderLayout.NORTH);
        p.add(sc,  BorderLayout.CENTER);
        return p;
    }

    // ── Formulaire gestion ────────────────────────────────────────
    private JPanel buildFormPanel() {
        JPanel p = new JPanel(new BorderLayout(0, 8));
        p.setBackground(CARD);
        p.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER, 1),
                BorderFactory.createEmptyBorder(10, 12, 10, 12)));
        p.setPreferredSize(new Dimension(0, 155));

        JLabel title = new JLabel("▸  GÉRER UN UTILISATEUR");
        title.setFont(SMALL); title.setForeground(FG_DIM);

        JPanel fields = new JPanel(new GridLayout(3, 2, 6, 6));
        fields.setOpaque(false);
        tfUsername = inputField();
        tfPassword = inputField();
        tfEmail    = inputField();
        fields.add(lbl("Utilisateur :")); fields.add(tfUsername);
        fields.add(lbl("Mot de passe:")); fields.add(tfPassword);
        fields.add(lbl("Email :"));       fields.add(tfEmail);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        btns.setOpaque(false);
        btnAdd    = btn("✚ Ajouter",   new Color(0,  55, 30), OK_COL);
        btnUpdate = btn("✎ Modifier",  new Color(20, 50, 90), ACCENT);
        btnDelete = btn("✖ Supprimer", new Color(70, 15, 15), ERR_COL);
        btnAdd.setEnabled(false); btnUpdate.setEnabled(false); btnDelete.setEnabled(false);
        btnAdd   .addActionListener(e -> addUser());
        btnUpdate.addActionListener(e -> updateUser());
        btnDelete.addActionListener(e -> deleteUser());
        btns.add(btnAdd); btns.add(btnUpdate); btns.add(btnDelete);

        p.add(title,  BorderLayout.NORTH);
        p.add(fields, BorderLayout.CENTER);
        p.add(btns,   BorderLayout.SOUTH);
        return p;
    }

    // ── Panneau TEST AUTHENTIFICATION ─────────────────────────────
    private JPanel buildTestPanel() {
        JPanel p = new JPanel(new BorderLayout(0, 8));
        p.setBackground(CARD);
        p.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(88,166,255,80), 1),
                BorderFactory.createEmptyBorder(10, 12, 10, 12)));
        p.setPreferredSize(new Dimension(0, 155));

        JLabel title = new JLabel("▸  TESTER L'AUTHENTIFICATION");
        title.setFont(SMALL); title.setForeground(ACCENT);

        JPanel fields = new JPanel(new GridLayout(2, 2, 6, 6));
        fields.setOpaque(false);
        tfTestUser = inputField();
        tfTestPass = inputField();
        fields.add(lbl("Utilisateur :")); fields.add(tfTestUser);
        fields.add(lbl("Mot de passe:")); fields.add(tfTestPass);

        // Bouton + résultat
        JPanel bottom = new JPanel(new BorderLayout(8, 0));
        bottom.setOpaque(false);

        btnTest = btn("▶ Tester", new Color(30, 60, 20), OK_COL);
        btnTest.setEnabled(false);
        btnTest.addActionListener(e -> testAuthentication());

        // Bandeau résultat
        pTestResult = new JPanel(new BorderLayout());
        pTestResult.setBackground(new Color(18, 24, 32));
        pTestResult.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER, 1, true),
                BorderFactory.createEmptyBorder(4, 10, 4, 10)));
        lbTestResult = new JLabel("─");
        lbTestResult.setFont(new Font("Consolas", Font.BOLD, 13));
        lbTestResult.setForeground(FG_DIM);
        pTestResult.add(lbTestResult, BorderLayout.CENTER);

        bottom.add(btnTest,     BorderLayout.WEST);
        bottom.add(pTestResult, BorderLayout.CENTER);

        p.add(title,  BorderLayout.NORTH);
        p.add(fields, BorderLayout.CENTER);
        p.add(bottom, BorderLayout.SOUTH);
        return p;
    }

    // ── Journal ───────────────────────────────────────────────────
    private JPanel buildLogPanel() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(CARD);
        p.setBorder(BorderFactory.createLineBorder(BORDER, 1));

        JPanel hdr = new JPanel(new BorderLayout());
        hdr.setBackground(new Color(18,24,32));
        hdr.setBorder(BorderFactory.createEmptyBorder(7,14,7,14));
        JLabel lt = new JLabel("▸  JOURNAL");
        lt.setFont(SMALL); lt.setForeground(FG_DIM);
        JButton clr = new JButton("Effacer");
        clr.setFont(new Font("Segoe UI",Font.PLAIN,10));
        clr.setForeground(FG_DIM); clr.setBackground(BORDER);
        clr.setBorderPainted(false); clr.setFocusPainted(false);
        clr.addActionListener(e -> logArea.setText(""));
        hdr.add(lt, BorderLayout.WEST); hdr.add(clr, BorderLayout.EAST);

        logArea = new JTextArea();
        logArea.setEditable(false);
        logArea.setFont(MONO);
        logArea.setBackground(new Color(6,10,14));
        logArea.setForeground(FG);
        logArea.setLineWrap(true);
        logArea.setWrapStyleWord(true);

        JScrollPane sc = new JScrollPane(logArea);
        sc.setBorder(BorderFactory.createEmptyBorder());
        sc.getViewport().setBackground(new Color(6,10,14));
        styleScrollBar(sc.getVerticalScrollBar());

        p.add(hdr, BorderLayout.NORTH);
        p.add(sc,  BorderLayout.CENTER);
        return p;
    }

    // ── Barre de statut ───────────────────────────────────────────
    private JPanel buildStatusBar() {
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 5));
        bar.setBackground(PANEL);
        bar.setBorder(BorderFactory.createMatteBorder(1,0,0,0,BORDER));
        bar.setPreferredSize(new Dimension(0, 28));
        lbStatusDot = new JLabel("●");
        lbStatusDot.setForeground(ERR_COL);
        lbStatusDot.setFont(new Font("Segoe UI",Font.PLAIN,14));
        lbStatus = new JLabel("Non connecté");
        lbStatus.setFont(UI); lbStatus.setForeground(FG_DIM);
        JLabel sep  = new JLabel("  |  "); sep.setForeground(BORDER);
        JLabel info = new JLabel("Serveur RMI · Port 1099 · users.json");
        info.setFont(new Font("Segoe UI",Font.PLAIN,11));
        info.setForeground(new Color(50,70,95));
        bar.add(lbStatusDot); bar.add(lbStatus); bar.add(sep); bar.add(info);
        return bar;
    }

    // ══════════════════════════════════════════════════════════════
    //  Actions
    // ══════════════════════════════════════════════════════════════

    private void connectToServer() {
        String host = tfHost.getText().trim();
        int    port;
        try { port = Integer.parseInt(tfPort.getText().trim()); }
        catch (NumberFormatException e) { log("⚠ Port invalide.", WARN); return; }

        log("Connexion à " + host + ":" + port + " ...", FG_DIM);
        client    = new RmiAuthClient(host, port);
        connected = client.connect();

        if (connected) {
            lbStatusDot.setForeground(OK_COL);
            lbStatus.setText("Connecté à " + host + ":" + port);
            btnConnect.setText("⟳ Reconnexion");
            btnRefresh.setEnabled(true);
            btnAdd.setEnabled(true); btnUpdate.setEnabled(true);
            btnDelete.setEnabled(true); btnTest.setEnabled(true);
            log("✓ Connexion RMI établie.", OK_COL);
            refreshTable();
        } else {
            lbStatusDot.setForeground(ERR_COL);
            lbStatus.setText("Connexion échouée");
            log("✗ Impossible de se connecter. Vérifiez que RmiAuthServer est démarré.", ERR_COL);
        }
    }

    private void refreshTable() {
        if (!connected) return;
        List<Map<String, String>> users = client.listUsers();
        tableModel.setRowCount(0);
        for (Map<String, String> u : users) {
            String created = u.getOrDefault("createdAt", "");
            if (created.length() > 19) created = created.substring(0, 19).replace("T", " ");
            tableModel.addRow(new Object[]{u.get("username"), u.get("email"), created});
        }
        lbUserCount.setText(users.size() + " utilisateur(s)");
        log("↻ Liste actualisée — " + users.size() + " utilisateur(s).", FG_DIM);
    }

    private void addUser() {
        String u = tfUsername.getText().trim();
        String p = tfPassword.getText().trim();
        String e = tfEmail.getText().trim();
        if (u.isEmpty() || p.isEmpty()) { log("⚠ Nom et mot de passe obligatoires.", WARN); return; }
        if (e.isEmpty()) e = u + "@localhost";
        if (client.createUser(u, p, e)) {
            log("✓ Utilisateur '" + u + "' créé.", OK_COL);
            refreshTable(); clearForm();
        } else {
            log("✗ Échec : '" + u + "' existe peut-être déjà.", ERR_COL);
        }
    }

    private void updateUser() {
        String u = tfUsername.getText().trim();
        String p = tfPassword.getText().trim();
        String e = tfEmail.getText().trim();
        if (u.isEmpty()) { log("⚠ Sélectionnez un utilisateur.", WARN); return; }
        if (client.updateUser(u, p, e)) {
            log("✓ Utilisateur '" + u + "' modifié.", OK_COL);
            refreshTable(); clearForm();
        } else {
            log("✗ Échec : '" + u + "' introuvable.", ERR_COL);
        }
    }

    private void deleteUser() {
        String u = tfUsername.getText().trim();
        if (u.isEmpty()) { log("⚠ Sélectionnez un utilisateur à supprimer.", WARN); return; }
        int ok = JOptionPane.showConfirmDialog(this,
                "Supprimer l'utilisateur '" + u + "' ?",
                "Confirmation", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (ok != JOptionPane.YES_OPTION) return;
        if (client.deleteUser(u)) {
            log("✓ Utilisateur '" + u + "' supprimé.", OK_COL);
            refreshTable(); clearForm();
        } else {
            log("✗ Échec : '" + u + "' introuvable.", ERR_COL);
        }
    }

    // ── Test authentification ─────────────────────────────────────
    /**
     * Teste l'authentification et affiche le résultat colorisé
     * dans le bandeau : AUTH_OK / AUTH_FAILED / USER_NOT_FOUND / INVALID_INPUT
     */
    private void testAuthentication() {
        String u = tfTestUser.getText().trim();
        String p = tfTestPass.getText().trim();

        String result = client.authenticateWithCode(u, p);
        log("TEST auth(" + u + ") → " + result,
                result.startsWith("AUTH_OK") ? OK_COL : ERR_COL);

        // Affichage dans le bandeau colorisé
        SwingUtilities.invokeLater(() -> {
            if (result.startsWith("AUTH_OK:")) {
                String token = result.substring(8);
                lbTestResult.setText("AUTH_OK  ✓  Jeton : " + token.substring(0, Math.min(18, token.length())) + "...");
                lbTestResult.setForeground(OK_COL);
                pTestResult .setBackground(new Color(0, 40, 20));
                pTestResult .setBorder(BorderFactory.createCompoundBorder(
                        BorderFactory.createLineBorder(OK_COL, 1, true),
                        BorderFactory.createEmptyBorder(4, 10, 4, 10)));
                log("   Jeton reçu : " + token, OK_COL);
                log("   Validation : " + (client.validateToken(token) ? "TOKEN_VALID ✓" : "TOKEN_INVALID ✗"),
                        client.validateToken(token) ? OK_COL : ERR_COL);

            } else {
                String msg;
                Color  col;
                switch (result) {
                    case "AUTH_FAILED":
                        msg = "AUTH_FAILED  ✗  Mot de passe incorrect";
                        col = ERR_COL; break;
                    case "USER_NOT_FOUND":
                        msg = "USER_NOT_FOUND  ✗  Utilisateur inexistant";
                        col = WARN; break;
                    case "INVALID_INPUT":
                        msg = "INVALID_INPUT  ✗  Champs vides";
                        col = WARN; break;
                    default:
                        msg = result + "  ✗";
                        col = ERR_COL; break;
                }
                lbTestResult.setText(msg);
                lbTestResult.setForeground(col);
                pTestResult .setBackground(new Color(40, 10, 10));
                pTestResult .setBorder(BorderFactory.createCompoundBorder(
                        BorderFactory.createLineBorder(col, 1, true),
                        BorderFactory.createEmptyBorder(4, 10, 4, 10)));
            }
        });
    }

    // ── Utilitaires ───────────────────────────────────────────────
    private void clearForm() {
        tfUsername.setText(""); tfPassword.setText(""); tfEmail.setText("");
        table.clearSelection();
    }

    private void log(String msg, Color color) {
        SwingUtilities.invokeLater(() -> {
            java.time.LocalTime t = java.time.LocalTime.now();
            String ts = String.format("%02d:%02d:%02d", t.getHour(), t.getMinute(), t.getSecond());
            logArea.append(ts + "  " + msg + "\n");
            logArea.setCaretPosition(logArea.getDocument().getLength());
        });
    }

    // ── Helpers UI ────────────────────────────────────────────────
    private JLabel lbl(String t) {
        JLabel l = new JLabel(t); l.setFont(UI_B); l.setForeground(FG_DIM); return l;
    }

    private JTextField smallField(String text, int w) {
        JTextField f = new JTextField(text);
        f.setFont(MONO); f.setPreferredSize(new Dimension(w, 28));
        f.setBackground(CARD); f.setForeground(FG); f.setCaretColor(FG);
        f.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER, 1),
                BorderFactory.createEmptyBorder(2, 6, 2, 6)));
        return f;
    }

    private JTextField inputField() {
        JTextField f = new JTextField();
        f.setFont(MONO);
        f.setBackground(new Color(10,14,20)); f.setForeground(FG); f.setCaretColor(FG);
        f.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER, 1),
                BorderFactory.createEmptyBorder(4, 8, 4, 8)));
        return f;
    }

    private JButton btn(String t, Color bg, Color fg) {
        JButton b = new JButton(t);
        b.setFont(UI_B); b.setBackground(bg); b.setForeground(fg);
        b.setFocusPainted(false); b.setOpaque(true);
        b.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(fg.darker().darker(), 1, true),
                BorderFactory.createEmptyBorder(5, 14, 5, 14)));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        Color bh = bg.brighter();
        b.addMouseListener(new MouseAdapter(){
            public void mouseEntered(MouseEvent e){b.setBackground(bh);}
            public void mouseExited (MouseEvent e){b.setBackground(bg);}
        });
        return b;
    }

    private void styleTable() {
        table.setBackground(CARD); table.setForeground(FG); table.setFont(MONO);
        table.setRowHeight(26); table.setGridColor(BORDER);
        table.setSelectionBackground(new Color(30,60,100));
        table.setSelectionForeground(FG);
        table.setShowHorizontalLines(true); table.setShowVerticalLines(false);
        JTableHeader h = table.getTableHeader();
        h.setBackground(new Color(18,24,32)); h.setForeground(FG_DIM);
        h.setFont(new Font("Segoe UI",Font.BOLD,11));
        h.setBorder(BorderFactory.createMatteBorder(0,0,1,0,BORDER));
    }

    private void styleScrollBar(JScrollBar sb) {
        sb.setBackground(BG); sb.setPreferredSize(new Dimension(7,0));
        sb.setUI(new javax.swing.plaf.basic.BasicScrollBarUI(){
            protected void configureScrollBarColors(){thumbColor=BORDER;trackColor=BG;}
            protected JButton createDecreaseButton(int o){return nb();}
            protected JButton createIncreaseButton(int o){return nb();}
            JButton nb(){JButton b=new JButton();b.setPreferredSize(new Dimension(0,0));return b;}
        });
    }

    // ══════════════════════════════════════════════════════════════
    public static void main(String[] args) {
        try { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()); }
        catch (Exception ignored) {}
        SwingUtilities.invokeLater(AdminGUI::new);
    }
}