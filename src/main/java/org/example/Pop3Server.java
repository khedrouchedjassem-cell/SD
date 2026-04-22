package org.example;

import org.example.db.DatabaseManager;
import org.example.db.EmailDAO;
import org.example.db.EmailDAO.Email;
import org.example.rmi.common.RmiAuthClient;

import java.io.*;
import java.net.*;
import java.util.*;

/**
 * Serveur POP3 — Phase 5
 * Les emails sont récupérés et supprimés depuis MySQL via EmailDAO.
 * L'authentification passe par RMI (+ fallback MySQL direct).
 */
public class Pop3Server {
    private static final int    PORT     = 110;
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
            System.out.println("POP3 Server started on port " + PORT);
            System.out.println("Storage: MySQL");
            while (true) {
                Socket cli = ss.accept();
                System.out.println("[POP3] Connexion depuis " + cli.getInetAddress());
                new Pop3Session(cli, authClient).start();
            }
        } catch (IOException e) {
            e.printStackTrace();
        } finally {
            DatabaseManager.close();
        }
    }
}

class Pop3Session extends Thread {
    private final Socket        socket;
    private final RmiAuthClient authClient;
    private BufferedReader      in;
    private PrintWriter         out;
    private String              username;
    private boolean             authenticated = false;

    // Emails chargés depuis MySQL à l'authentification
    private List<Email>   emails;
    private List<Boolean> deleteFlags;

    Pop3Session(Socket s, RmiAuthClient a) {
        this.socket = s; this.authClient = a; setDaemon(true);
    }

    @Override
    public void run() {
        try {
            in  = new BufferedReader(new InputStreamReader(socket.getInputStream()));
            out = new PrintWriter(socket.getOutputStream(), true);
            out.println("+OK POP3 server ready (MySQL storage)");

            String line;
            while ((line = in.readLine()) != null) {
                line = line.replace("\r", "").trim();
                if (line.isEmpty()) continue;
                System.out.println("[POP3] Received: " + line);

                String[] p   = line.split(" ", 2);
                String   cmd = p[0].toUpperCase();
                String   arg = p.length > 1 ? p[1].trim() : "";

                switch (cmd) {
                    case "USER": doUser(arg);   break;
                    case "PASS": doPass(arg);   break;
                    case "STAT": doStat();      break;
                    case "LIST": doList();      break;
                    case "RETR": doRetr(arg);   break;
                    case "DELE": doDele(arg);   break;
                    case "RSET": doRset();      break;
                    case "UIDL": doUidl(arg);   break;
                    case "NOOP": if(!authenticated){out.println("-ERR Auth requise");}else out.println("+OK"); break;
                    case "QUIT": doQuit(); return;
                    default:     out.println("-ERR Commande inconnue"); break;
                }
            }
        } catch (IOException e) {
            System.err.println("[POP3] Erreur: " + e.getMessage());
        } finally {
            try { socket.close(); } catch (IOException ignored) {}
        }
    }

    // ── USER ──────────────────────────────────────────────────────
    private void doUser(String arg) {
        // Tolérer si le client envoie 'user2@localhost' à la place de 'user2'
        String dbUser = arg.contains("@") ? arg.split("@")[0] : arg;
        
        boolean exists = false;
        if (authClient != null && authClient.isConnected()) {
            exists = authClient.userExists(dbUser);
        }
        if (!exists) {
            exists = EmailDAO.userExists(dbUser);
        }
        
        if (!exists) { out.println("-ERR Utilisateur introuvable"); return; }
        username = dbUser;
        out.println("+OK Utilisateur accepté");
    }

    // ── PASS (authentification MySQL via RMI ou direct) ───────────
    private void doPass(String arg) {
        if (username == null) { out.println("-ERR USER requis d'abord"); return; }

        boolean ok = false;
        if (authClient != null && authClient.isConnected()) {
            ok = authClient.authenticate(username, arg);
        }
        if (!ok) {
            // Fallback : vérification directe en MySQL (priorité BDD)
            String hash = sha256(arg);
            ok = EmailDAO.authenticateUser(username, hash);
        }

        if (!ok) {
            username = null;
            out.println("-ERR Mot de passe invalide");
            return;
        }

        authenticated = true;
        // ── Chargement des emails depuis MySQL ──────────────────
        emails      = EmailDAO.fetchEmails(username);
        deleteFlags = new ArrayList<>();
        for (int i = 0; i < emails.size(); i++) deleteFlags.add(false);

        out.println("+OK Mot de passe accepté — " + emails.size() + " message(s)");
    }

    // ── STAT ──────────────────────────────────────────────────────
    private void doStat() {
        if (!authenticated) { out.println("-ERR Auth requise"); return; }
        long total = emails.stream().mapToLong(Email::size).sum();
        out.println("+OK " + emails.size() + " " + total);
    }

    // ── LIST ──────────────────────────────────────────────────────
    private void doList() {
        if (!authenticated) { out.println("-ERR Auth requise"); return; }
        out.println("+OK " + emails.size() + " messages");
        for (int i = 0; i < emails.size(); i++)
            out.println((i + 1) + " " + emails.get(i).size());
        out.println(".");
    }

    // ── RETR ──────────────────────────────────────────────────────
    private void doRetr(String arg) {
        if (!authenticated) { out.println("-ERR Auth requise"); return; }
        try {
            int idx = Integer.parseInt(arg.replaceAll("[^0-9]", "")) - 1;
            if (idx < 0 || idx >= emails.size()) { out.println("-ERR Message inexistant"); return; }
            String body = emails.get(idx).toRfc5322();
            out.println("+OK " + body.getBytes().length + " octets");
            // Envoi ligne par ligne
            for (String l : body.split("\r\n")) out.println(l);
            out.println(".");
        } catch (NumberFormatException e) { out.println("-ERR Numéro invalide"); }
    }

    // ── DELE (marquage logique — appliqué lors du QUIT) ───────────
    private void doDele(String arg) {
        if (!authenticated) { out.println("-ERR Auth requise"); return; }
        try {
            int idx = Integer.parseInt(arg.replaceAll("[^0-9]", "")) - 1;
            if (idx < 0 || idx >= emails.size()) { out.println("-ERR Message inexistant"); return; }
            if (deleteFlags.get(idx)) { out.println("-ERR Déjà marqué"); return; }
            deleteFlags.set(idx, true);
            out.println("+OK Marqué pour suppression");
        } catch (NumberFormatException e) { out.println("-ERR Numéro invalide"); }
    }

    // ── RSET ──────────────────────────────────────────────────────
    private void doRset() {
        if (!authenticated) { out.println("-ERR Auth requise"); return; }
        for (int i = 0; i < deleteFlags.size(); i++) deleteFlags.set(i, false);
        out.println("+OK Marques annulées");
    }

    // ── UIDL ──────────────────────────────────────────────────────
    private void doUidl(String arg) {
        if (!authenticated) { out.println("-ERR Auth requise"); return; }
        if (arg.isEmpty()) {
            out.println("+OK");
            for (int i = 0; i < emails.size(); i++)
                out.println((i + 1) + " " + emails.get(i).id);
            out.println(".");
        } else {
            try {
                int idx = Integer.parseInt(arg.trim()) - 1;
                if (idx < 0 || idx >= emails.size()) { out.println("-ERR Message inexistant"); return; }
                out.println("+OK " + (idx+1) + " " + emails.get(idx).id);
            } catch (NumberFormatException e) { out.println("-ERR Numéro invalide"); }
        }
    }

    // ── QUIT : suppression réelle en MySQL des emails marqués ─────
    private void doQuit() {
        if (authenticated) {
            for (int i = 0; i < emails.size(); i++) {
                if (deleteFlags.get(i)) {
                    boolean ok = EmailDAO.deleteEmail(emails.get(i).id);
                    System.out.println("[POP3] delete_email(id=" + emails.get(i).id + ") → " + ok);
                }
            }
        }
        out.println("+OK POP3 server signing off");
    }

    // ── SHA-256 (fallback sans RMI) ───────────────────────────────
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