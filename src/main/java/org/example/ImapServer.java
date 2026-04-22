package org.example;

import org.example.db.DatabaseManager;
import org.example.db.EmailDAO;
import org.example.db.EmailDAO.Email;
import org.example.rmi.common.RmiAuthClient;

import java.io.*;
import java.net.*;
import java.util.*;

/**
 * Serveur IMAP — Phase 5
 * Les emails sont récupérés depuis MySQL. Le flag \Seen est persisté
 * via EmailDAO.markEmailRead() (colonne is_read en MySQL).
 */
public class ImapServer {
    private static final int    PORT     = 143;
    private static final String RMI_HOST = "localhost";
    private static final int    RMI_PORT = 1099;
    private static RmiAuthClient authClient;

    public static void main(String[] args) {
        if (!DatabaseManager.testConnection()) {
            System.err.println("FATAL: MySQL indisponible. Arrêt.");
            System.exit(1);
        }
        authClient = new RmiAuthClient(RMI_HOST, RMI_PORT);
        if (!authClient.connect())
            System.err.println("Warning: RMI indisponible — fallback MySQL direct.");

        try (ServerSocket ss = new ServerSocket(PORT)) {
            System.out.println("IMAP Server started on port " + PORT);
            System.out.println("Storage: MySQL");
            while (true) {
                Socket cli = ss.accept();
                System.out.println("[IMAP] Connexion depuis " + cli.getInetAddress());
                new ImapSession(cli, authClient).start();
            }
        } catch (IOException e) {
            e.printStackTrace();
        } finally {
            DatabaseManager.close();
        }
    }
}

class ImapSession extends Thread {
    private final Socket        socket;
    private final RmiAuthClient authClient;
    private BufferedReader      in;
    private PrintWriter         out;

    private enum State { NOT_AUTHENTICATED, AUTHENTICATED, SELECTED, LOGOUT }
    private State  state = State.NOT_AUTHENTICATED;
    private String username;
    private List<Email> messages = new ArrayList<>();

    ImapSession(Socket s, RmiAuthClient a) {
        this.socket = s; this.authClient = a; setDaemon(true);
    }

    @Override
    public void run() {
        try {
            in  = new BufferedReader(new InputStreamReader(socket.getInputStream()));
            out = new PrintWriter(socket.getOutputStream(), true);
            send("* OK [CAPABILITY IMAP4rev1] IMAP server ready (MySQL storage)");

            String line;
            while ((line = in.readLine()) != null && state != State.LOGOUT) {
                line = line.replace("\r", "");
                System.out.println("[IMAP] Received: " + line);
                String[] p = line.split(" ", 3);
                if (p.length < 2) { out.println("* BAD Command parsing failed"); continue; }
                String tag = p[0], cmd = p[1].toUpperCase(), args = p.length > 2 ? p[2] : "";
                try { route(tag, cmd, args); }
                catch (Exception e) { send(tag + " BAD Error: " + e.getMessage()); }
            }
        } catch (IOException e) {
            System.err.println("[IMAP] Erreur: " + e.getMessage());
        } finally {
            try { socket.close(); } catch (IOException ignored) {}
        }
    }

    private void send(String m) { out.println(m); }

    private void route(String tag, String cmd, String args) {
        switch (cmd) {
            case "CAPABILITY": send("* CAPABILITY IMAP4rev1"); send(tag+" OK CAPABILITY completed"); break;
            case "LOGIN":   doLogin(tag, args);  break;
            case "LOGOUT":  doLogout(tag);       break;
            case "SELECT":  doSelect(tag, args); break;
            case "LIST":    doList(tag);         break;
            case "FETCH":   doFetch(tag, args);  break;
            case "STORE":   doStore(tag, args);  break;
            case "SEARCH":  doSearch(tag, args); break;
            case "NOOP":    send(tag+" OK NOOP completed"); break;
            default:        send(tag+" BAD Commande inconnue"); break;
        }
    }

    // ── LOGIN ──────────────────────────────────────────────────────
    private void doLogin(String tag, String args) {
        if (state != State.NOT_AUTHENTICATED) { send(tag+" BAD Déjà connecté"); return; }
        String[] p = args.split("\\s+", 2);
        if (p.length < 2) { send(tag+" BAD LOGIN requiert username et password"); return; }
        String user = sq(p[0]), pass = sq(p[1]);

        // Tolérer si le client s'authentifie avec 'user2@localhost' au lieu de 'user2'
        String dbUser = user.contains("@") ? user.split("@")[0] : user;

        boolean ok = false;
        if (authClient != null && authClient.isConnected()) {
            ok = authClient.authenticate(dbUser, pass);
        }
        if (!ok) {
            ok = EmailDAO.authenticateUser(dbUser, sha256(pass));
        }

        if (!ok) { send(tag+" NO Login failed"); return; }

        username = dbUser;
        state    = State.AUTHENTICATED;
        System.out.println("[IMAP] Login réussi: " + username);
        send(tag+" OK LOGIN completed");
    }

    // ── LOGOUT ────────────────────────────────────────────────────
    private void doLogout(String tag) {
        send("* BYE Server closing connection");
        send(tag+" OK LOGOUT completed");
        state = State.LOGOUT;
    }

    // ── SELECT ────────────────────────────────────────────────────
    private void doSelect(String tag, String mailbox) {
        if (state != State.AUTHENTICATED && state != State.SELECTED) { send(tag+" NO Not authenticated"); return; }
        mailbox = sq(mailbox.trim());
        if (!mailbox.equalsIgnoreCase("INBOX")) { send(tag+" NO [CANNOT] Mailbox does not exist"); return; }

        // ── Chargement depuis MySQL ──────────────────────────────
        messages = EmailDAO.fetchEmails(username);
        state    = State.SELECTED;

        send("* " + messages.size() + " EXISTS");
        send("* 0 RECENT");
        send("* OK [UIDVALIDITY 1] UIDs valid");
        send("* OK [UIDNEXT " + (messages.isEmpty() ? 1 : messages.get(messages.size()-1).id + 1) + "] Next UID");
        send("* FLAGS (\\Seen \\Answered \\Flagged \\Deleted \\Draft)");
        send("* OK [PERMANENTFLAGS (\\Seen)] Limited");
        send(tag+" OK [READ-WRITE] SELECT completed");
    }

    // ── LIST ──────────────────────────────────────────────────────
    private void doList(String tag) {
        if (state == State.NOT_AUTHENTICATED) { send(tag+" NO Not authenticated"); return; }
        send("* LIST (\\NoInferiors) \"/\" \"INBOX\"");
        send(tag+" OK LIST completed");
    }

    // ── FETCH ─────────────────────────────────────────────────────
    private void doFetch(String tag, String args) {
        if (state != State.SELECTED) { send(tag+" NO No mailbox selected"); return; }
        String[] p = args.split(" ", 2);
        if (p.length < 2) { send(tag+" BAD FETCH invalide"); return; }

        List<Integer> nums  = parseMsgSet(p[0]);
        String        items = p[1].toUpperCase();

        for (int n : nums) {
            if (n >= 1 && n <= messages.size()) {
                Email msg = messages.get(n - 1);
                StringBuilder r = new StringBuilder("* " + n + " FETCH (");
                boolean first = true;

                if (items.contains("BODY[HEADER]") || items.contains("BODY.PEEK[HEADER]")) {
                    String hdr = buildHeader(msg);
                    if (!first) r.append(" ");
                    r.append("BODY[HEADER] {").append(hdr.getBytes().length).append("}");
                    first = false;
                }
                if (items.contains("BODY[TEXT]")) {
                    if (!first) r.append(" ");
                    r.append("BODY[TEXT] {").append(msg.content.getBytes().length).append("}");
                    first = false;
                }
                if (items.contains("FLAGS")) {
                    if (!first) r.append(" ");
                    r.append("FLAGS (").append(msg.isRead ? "\\Seen " : "").append(")");
                    first = false;
                }
                if (items.contains("INTERNALDATE")) {
                    if (!first) r.append(" ");
                    r.append("INTERNALDATE \"").append(msg.sentAt).append("\"");
                    first = false;
                }
                r.append(")");
                send(r.toString());

                if (items.contains("BODY[HEADER]")) {
                    out.println(buildHeader(msg)); out.println();
                }
                if (items.contains("BODY[TEXT]")) {
                    out.println(msg.content); out.println();
                }

                // Marquer comme lu si BODY demandé sans PEEK
                if (items.contains("BODY[") && !items.contains("PEEK")) {
                    EmailDAO.markEmailRead(msg.id);
                    msg.isRead = true;
                }
            }
        }
        send(tag+" OK FETCH completed");
    }

    // ── STORE ─────────────────────────────────────────────────────
    private void doStore(String tag, String args) {
        if (state != State.SELECTED) { send(tag+" NO No mailbox selected"); return; }
        String[] p = args.split(" ", 3);
        if (p.length < 3) { send(tag+" BAD STORE invalide"); return; }

        List<Integer> nums = parseMsgSet(p[0]);
        for (int n : nums) {
            if (n >= 1 && n <= messages.size()) {
                Email msg = messages.get(n - 1);
                if (p[1].toUpperCase().contains("+FLAGS") && p[2].toUpperCase().contains("\\SEEN")) {
                    // ── Persistance MySQL du flag \Seen ──────────
                    EmailDAO.markEmailRead(msg.id);
                    msg.isRead = true;
                }
                if (p[1].toUpperCase().contains("-FLAGS") && p[2].toUpperCase().contains("\\SEEN")) {
                    msg.isRead = false;
                }
                send("* " + n + " FETCH (FLAGS (" + (msg.isRead ? "\\Seen" : "") + "))");
            }
        }
        send(tag+" OK STORE completed");
    }

    // ── SEARCH ────────────────────────────────────────────────────
    private void doSearch(String tag, String args) {
        if (state != State.SELECTED) { send(tag+" NO No mailbox selected"); return; }
        List<Integer> res = new ArrayList<>();
        String a = args.toUpperCase();
        if (a.contains("UNSEEN")) {
            for (int i = 0; i < messages.size(); i++)
                if (!messages.get(i).isRead) res.add(i + 1);
        } else {
            for (int i = 1; i <= messages.size(); i++) res.add(i);
        }
        StringBuilder sb = new StringBuilder("* SEARCH");
        for (int n : res) sb.append(" ").append(n);
        send(sb.toString());
        send(tag+" OK SEARCH completed");
    }

    // ── Utilitaires ───────────────────────────────────────────────
    private String buildHeader(Email m) {
        return "From: "    + m.sender    + "\r\n"
                + "To: "      + m.recipient + "\r\n"
                + "Subject: " + m.subject   + "\r\n"
                + "Date: "    + m.sentAt    + "\r\n";
    }

    private List<Integer> parseMsgSet(String s) {
        List<Integer> r = new ArrayList<>();
        s = s.trim();
        if (s.equals("*")) { if (!messages.isEmpty()) r.add(messages.size()); }
        else if (s.contains(":")) {
            String[] p = s.split(":");
            try { int st=Integer.parseInt(p[0]),en=Integer.parseInt(p[1]);
                for (int i=st;i<=en;i++) r.add(i); }
            catch (NumberFormatException ignored) {}
        } else { try { r.add(Integer.parseInt(s)); } catch (NumberFormatException ignored) {} }
        return r;
    }

    private String sq(String s) {
        return (s.startsWith("\"") && s.endsWith("\"")) ? s.substring(1, s.length()-1) : s;
    }

    private static String sha256(String input) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] h = md.digest(input.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : h) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) { throw new RuntimeException(e); }
    }
}