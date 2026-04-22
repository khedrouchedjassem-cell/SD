package org.example.db;

import java.sql.*;
import java.util.ArrayList;
import java.util.List;

/**
 * DAO pour les opérations MySQL sur users et emails.
 * MODIFICATION : users.username est la PK — plus de colonne id dans users.
 */
public class EmailDAO {

    // ══════════════════════════════════════════════════════════════
    //  Bean Email
    // ══════════════════════════════════════════════════════════════
    public static class Email {
        public final int     id;          // PK de emails
        public final String  sender;
        public final String  recipient;   // FK → users.username
        public final String  subject;
        public final String  content;
        public final String  sentAt;
        public       boolean isRead;
        public       boolean isDeleted;

        public Email(int id, String sender, String recipient,
                     String subject, String content,
                     String sentAt, boolean isRead, boolean isDeleted) {
            this.id        = id;
            this.sender    = sender;
            this.recipient = recipient;
            this.subject   = subject;
            this.content   = content;
            this.sentAt    = sentAt;
            this.isRead    = isRead;
            this.isDeleted = isDeleted;
        }

        public String toRfc5322() {
            return "From: "    + sender    + "\r\n"
                    + "To: "      + recipient + "\r\n"
                    + "Subject: " + subject   + "\r\n"
                    + "Date: "    + sentAt    + "\r\n"
                    + "\r\n"
                    + content;
        }

        public long size() { return toRfc5322().getBytes().length; }
    }

    // ══════════════════════════════════════════════════════════════
    //  Utilisateurs  (PK = username)
    // ══════════════════════════════════════════════════════════════

    /** Vérifie les identifiants. */
    public static boolean authenticateUser(String username, String passwordHash) {
        try (CallableStatement cs = DatabaseManager.getConnection()
                .prepareCall("{CALL authenticate_user(?, ?, ?)}")) {
            cs.setString(1, username);
            cs.setString(2, passwordHash);
            cs.registerOutParameter(3, Types.BOOLEAN);
            cs.execute();
            boolean ok = cs.getBoolean(3);
            System.out.println("[DB] authenticate_user(" + username + ") → " + ok);
            return ok;
        } catch (SQLException e) {
            System.err.println("[DB] authenticate_user: " + e.getMessage());
            return false;
        }
    }

    /** Vérifie l'existence d'un utilisateur actif. */
    public static boolean userExists(String username) {
        try (CallableStatement cs = DatabaseManager.getConnection()
                .prepareCall("{CALL user_exists(?, ?)}")) {
            cs.setString(1, username);
            cs.registerOutParameter(2, Types.BOOLEAN);
            cs.execute();
            return cs.getBoolean(2);
        } catch (SQLException e) {
            System.err.println("[DB] user_exists: " + e.getMessage());
            return false;
        }
    }

    /**
     * Crée un utilisateur.
     * username est la PK → retourne false si déjà pris.
     */
    public static boolean createUser(String username, String passwordHash, String email) {
        try (CallableStatement cs = DatabaseManager.getConnection()
                .prepareCall("{CALL create_user(?, ?, ?, ?)}")) {
            cs.setString(1, username);
            cs.setString(2, passwordHash);
            cs.setString(3, email);
            cs.registerOutParameter(4, Types.BOOLEAN);
            cs.execute();
            boolean ok = cs.getBoolean(4);
            System.out.println("[DB] create_user(" + username + ") → " + ok);
            return ok;
        } catch (SQLException e) {
            System.err.println("[DB] create_user: " + e.getMessage());
            return false;
        }
    }

    /** Désactive un utilisateur (suppression logique). */
    public static boolean deleteUser(String username) {
        try (CallableStatement cs = DatabaseManager.getConnection()
                .prepareCall("{CALL delete_user(?, ?)}")) {
            cs.setString(1, username);
            cs.registerOutParameter(2, Types.BOOLEAN);
            cs.execute();
            boolean ok = cs.getBoolean(2);
            System.out.println("[DB] delete_user(" + username + ") → " + ok);
            return ok;
        } catch (SQLException e) {
            System.err.println("[DB] delete_user: " + e.getMessage());
            return false;
        }
    }

    /** Met à jour le mot de passe. */
    public static boolean updatePassword(String username, String newHash) {
        try (CallableStatement cs = DatabaseManager.getConnection()
                .prepareCall("{CALL update_password(?, ?, ?)}")) {
            cs.setString(1, username);
            cs.setString(2, newHash);
            cs.registerOutParameter(3, Types.BOOLEAN);
            cs.execute();
            return cs.getBoolean(3);
        } catch (SQLException e) {
            System.err.println("[DB] update_password: " + e.getMessage());
            return false;
        }
    }

    /**
     * Liste tous les utilisateurs actifs.
     * Retourne : [username, email, created_at] — pas d'id.
     */
    public static List<String[]> listUsers() {
        List<String[]> list = new ArrayList<>();
        try (PreparedStatement ps = DatabaseManager.getConnection()
                .prepareStatement(
                        "SELECT username, email, created_at " +
                                "FROM   users " +
                                "WHERE  is_active = TRUE " +
                                "ORDER  BY username")) {
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                list.add(new String[]{
                        rs.getString("username"),   // PK
                        rs.getString("email"),
                        rs.getString("created_at")
                });
            }
        } catch (SQLException e) {
            System.err.println("[DB] listUsers: " + e.getMessage());
        }
        return list;
    }

    // ══════════════════════════════════════════════════════════════
    //  Emails  (PK = id auto-increment, FK recipient → users.username)
    // ══════════════════════════════════════════════════════════════

    /**
     * Stocke un email.
     * @return id de l'email inséré, -1 si erreur.
     */
    public static int storeEmail(String sender, String recipient,
                                 String subject, String content) {
        try (CallableStatement cs = DatabaseManager.getConnection()
                .prepareCall("{CALL store_email(?, ?, ?, ?, ?)}")) {
            cs.setString(1, sender);
            cs.setString(2, recipient);
            cs.setString(3, subject);
            cs.setString(4, content);
            cs.registerOutParameter(5, Types.INTEGER);
            cs.execute();
            int id = cs.getInt(5);
            System.out.println("[DB] store_email → id=" + id + " to=" + recipient);
            return id;
        } catch (SQLException e) {
            System.err.println("[DB] store_email: " + e.getMessage());
            return -1;
        }
    }

    /**
     * Récupère les emails non supprimés d'un destinataire.
     * recipient = username (PK de users via FK).
     */
    public static List<Email> fetchEmails(String recipient) {
        List<Email> list = new ArrayList<>();
        try (CallableStatement cs = DatabaseManager.getConnection()
                .prepareCall("{CALL fetch_emails(?)}")) {
            cs.setString(1, recipient);
            ResultSet rs = cs.executeQuery();
            while (rs.next()) {
                list.add(new Email(
                        rs.getInt    ("id"),
                        rs.getString ("sender"),
                        rs.getString ("recipient"),
                        rs.getString ("subject"),
                        rs.getString ("content"),
                        rs.getString ("sent_at"),
                        rs.getBoolean("is_read"),
                        rs.getBoolean("is_deleted")
                ));
            }
            System.out.println("[DB] fetch_emails(" + recipient + ") → " + list.size());
        } catch (SQLException e) {
            System.err.println("[DB] fetch_emails: " + e.getMessage());
        }
        return list;
    }

    /** Supprime logiquement un email par son id. */
    public static boolean deleteEmail(int emailId) {
        try (CallableStatement cs = DatabaseManager.getConnection()
                .prepareCall("{CALL delete_email(?, ?)}")) {
            cs.setInt(1, emailId);
            cs.registerOutParameter(2, Types.BOOLEAN);
            cs.execute();
            boolean ok = cs.getBoolean(2);
            System.out.println("[DB] delete_email(id=" + emailId + ") → " + ok);
            return ok;
        } catch (SQLException e) {
            System.err.println("[DB] delete_email: " + e.getMessage());
            return false;
        }
    }

    /** Marque un email comme lu (flag \Seen IMAP). */
    public static void markEmailRead(int emailId) {
        try (CallableStatement cs = DatabaseManager.getConnection()
                .prepareCall("{CALL mark_email_read(?)}")) {
            cs.setInt(1, emailId);
            cs.execute();
            System.out.println("[DB] mark_email_read(id=" + emailId + ")");
        } catch (SQLException e) {
            System.err.println("[DB] mark_email_read: " + e.getMessage());
        }
    }
}