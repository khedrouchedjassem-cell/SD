package org.example;

import org.example.db.DatabaseManager;
import org.example.db.EmailDAO;
import org.example.rmi.common.RmiAuthClient;

import java.io.*;
import java.net.*;
import java.text.SimpleDateFormat;
import java.util.*;

/**
 * Serveur SMTP — Phase 5
 * Les emails sont désormais stockés dans MySQL via EmailDAO.storeEmail().
 * L'authentification de l'expéditeur passe toujours par RMI.
 */
public class SmtpServer {
    private static final int    PORT     = 25;
    private static final String RMI_HOST = "localhost";
    private static final int    RMI_PORT = 1099;

    private static RmiAuthClient authClient;

    public static void main(String[] args) {
        // ── Connexion MySQL ──────────────────────────────────────
        if (!DatabaseManager.testConnection()) {
            System.err.println("FATAL: Impossible de se connecter à MySQL. Arrêt.");
            System.exit(1);
        }

        // ── Connexion RMI ────────────────────────────────────────
        authClient = new RmiAuthClient(RMI_HOST, RMI_PORT);
        if (!authClient.connect()) {
            System.err.println("Warning: RMI indisponible — authentification désactivée.");
        }

        try (ServerSocket serverSocket = new ServerSocket(PORT)) {
            System.out.println("SMTP Server started on port " + PORT);
            System.out.println("Storage: MySQL (" + DatabaseManager.class.getSimpleName() + ")");
            while (true) {
                Socket client = serverSocket.accept();
                new SmtpSession(client, authClient).start();
            }
        } catch (IOException e) {
            e.printStackTrace();
        } finally {
            DatabaseManager.close();
        }
    }
}

class SmtpSession extends Thread {
    private Socket         socket;
    private BufferedReader in;
    private PrintWriter    out;
    private RmiAuthClient  authClient;

    private enum S { CONNECTED, HELO, MAIL, RCPT, DATA }
    private S      state  = S.CONNECTED;
    private String sender = "";
    private final List<String> recipients = new ArrayList<>();
    private final StringBuilder dataBuf   = new StringBuilder();

    SmtpSession(Socket s, RmiAuthClient a) { this.socket = s; this.authClient = a; setDaemon(true); }

    @Override
    public void run() {
        try {
            in  = new BufferedReader(new InputStreamReader(socket.getInputStream()));
            out = new PrintWriter(socket.getOutputStream(), true);
            out.println("220 smtp.example.com Service Ready");

            String line;
            while ((line = in.readLine()) != null) {
                line = line.replace("\r", "");

                // ── Phase DATA ───────────────────────────────────
                // Ne pas supprimer les lignes vides ici, car elles séparent les headers du body !
                if (state == S.DATA) {
                    if (line.equals(".")) {
                        storeEmailMySQL();
                        dataBuf.setLength(0);
                        state = S.HELO;
                        out.println("250 OK: Message accepté pour livraison");
                    } else {
                        if (line.startsWith(".")) line = line.substring(1);
                        dataBuf.append(line).append("\r\n");
                    }
                    continue;
                }

                line = line.trim();
                if (line.isEmpty()) continue;
                System.out.println("[SMTP] Received: " + line);

                String cmd = line.split(" ", 2)[0].toUpperCase();
                String arg = line.contains(" ") ? line.substring(line.indexOf(' ') + 1).trim() : "";

                switch (cmd) {
                    case "HELO": state = S.HELO; sender = ""; recipients.clear();
                        out.println("250 Hello " + arg); break;
                    case "EHLO": state = S.HELO; sender = ""; recipients.clear();
                        out.println("250-Hello " + socket.getInetAddress());
                        out.println("250-SIZE 10240000"); out.println("250-8BITMIME"); out.println("250 HELP"); break;
                    case "MAIL": doMail(arg);   break;
                    case "RCPT": doRcpt(arg);   break;
                    case "DATA": doData();      break;
                    case "NOOP": out.println("250 OK"); break;
                    case "RSET": sender=""; recipients.clear(); dataBuf.setLength(0);
                        if(state!=S.CONNECTED) state=S.HELO; out.println("250 OK"); break;
                    case "QUIT": out.println("221 smtp.example.com Fermeture"); return;
                    default:     out.println("500 Commande non reconnue"); break;
                }
            }
        } catch (IOException e) {
            System.err.println("[SMTP] Erreur session: " + e.getMessage());
        } finally {
            try { socket.close(); } catch (IOException ignored) {}
        }
    }

    private void doMail(String arg) {
        if (state != S.HELO && state != S.MAIL && state != S.RCPT) { out.println("503 Séquence incorrecte"); return; }
        if (!arg.toUpperCase().matches("^FROM:\\s*<[^>]*>$")) { out.println("501 Erreur syntaxe"); return; }
        String e = arg.substring(5).trim(); e = e.substring(1, e.length()-1).trim();
        // Vérification RMI de l'expéditeur, avec fallback MySQL
        String user = e.contains("@") ? e.split("@")[0] : e;
        
        boolean exists = false;
        if (authClient != null && authClient.isConnected()) {
            exists = authClient.userExists(user);
        }
        // Si RMI a dit faux (ou est déconnecté), on check MySQL (Priorité à la BDD !)
        if (!exists) {
            exists = EmailDAO.userExists(user);
        }
        
        if (!exists) {
            out.println("550 Expéditeur rejeté — utilisateur inconnu"); return;
        }
        sender = e; state = S.MAIL; recipients.clear(); out.println("250 OK");
    }

    private void doRcpt(String arg) {
        if (state != S.MAIL && state != S.RCPT) { out.println("503 Séquence incorrecte"); return; }
        if (!arg.toUpperCase().startsWith("TO:"))  { out.println("501 Erreur syntaxe"); return; }
        String e = arg.substring(3).trim().replaceAll("[<>]", "").trim();
        int at = e.indexOf('@');
        if (at <= 0 || at >= e.length()-1) { out.println("501 Email invalide"); return; }
        recipients.add(e); state = S.RCPT; out.println("250 OK");
    }

    private void doData() {
        if (state != S.RCPT || recipients.isEmpty()) { out.println("503 Séquence incorrecte"); return; }
        state = S.DATA; out.println("354 Envoyez le message; terminez par <CRLF>.<CRLF>");
    }

    // ── Stockage MySQL ────────────────────────────────────────────
    /**
     * Parse le corps du DATA et appelle EmailDAO.storeEmail()
     * pour chaque destinataire.
     */
    private void storeEmailMySQL() {
        String[] parts  = dataBuf.toString().split("\r\n\r\n", 2);
        String   hdrs   = parts.length > 0 ? parts[0] : "";
        String   body   = parts.length > 1 ? parts[1] : "";
        String   subject = "(no subject)";

        // Si aucune ligne vide n'est trouvée (souvent à cause d'un copier/coller capricieux sous Windows Telnet)
        if (parts.length == 1) {
            StringBuilder bodyBuilder = new StringBuilder();
            for (String line : hdrs.split("\r\n")) {
                if (line.toLowerCase().startsWith("subject:")) {
                    subject = line.substring(8).trim();
                } else if (!line.trim().isEmpty()) {
                    bodyBuilder.append(line).append("\r\n");
                }
            }
            body = bodyBuilder.toString().trim();
        } else {
            for (String h : hdrs.split("\r\n")) {
                if (h.toLowerCase().startsWith("subject:")) { 
                    subject = h.substring(8).trim(); break; 
                }
            }
        }

        for (String rcpt : recipients) {
            // Extraire le username pour la clé étrangère (ex: user2@localhost -> user2)
            String dbRecipient = rcpt.contains("@") ? rcpt.split("@")[0] : rcpt;
            int id = EmailDAO.storeEmail(sender, dbRecipient, subject, body);
            if (id > 0) System.out.println("[SMTP] Email stocké en MySQL → id=" + id + " dest=" + dbRecipient);
            else        System.err.println("[SMTP] Échec stockage MySQL pour " + dbRecipient);
        }
    }
}