package org.example.db;

import java.sql.*;

/**
 * Gestionnaire de connexion JDBC vers MySQL.
 * Fournit une connexion unique (singleton) partagée par les sessions.
 *
 * Dépendance Maven à ajouter dans pom.xml :
 * <dependency>
 *   <groupId>com.mysql</groupId>
 *   <artifactId>mysql-connector-j</artifactId>
 *   <version>8.3.0</version>
 * </dependency>
 */
public class DatabaseManager {

    // ── Configuration ─────────────────────────────────────────────
    private static final String HOST     = "localhost";
    private static final int    PORT     = 3306;
    private static final String DATABASE = "mailserver_db";
    private static final String USER     = "root";
    private static final String PASSWORD = "";               // ← mot de passe vide par défaut XAMPP/WAMP

    private static final String URL =
            "jdbc:mysql://" + HOST + ":" + PORT + "/" + DATABASE
                    + "?useSSL=false&serverTimezone=UTC&characterEncoding=UTF-8";

    // ── Connexion singleton ───────────────────────────────────────
    private static Connection connection;

    private DatabaseManager() {}

    /**
     * Retourne la connexion MySQL.
     * Crée ou recréée la connexion si elle est fermée ou nulle.
     */
    public static synchronized Connection getConnection() throws SQLException {
        if (connection == null || connection.isClosed()) {
            try {
                Class.forName("com.mysql.cj.jdbc.Driver");
                connection = DriverManager.getConnection(URL, USER, PASSWORD);
                System.out.println("[DB] Connexion MySQL établie → " + DATABASE);
            } catch (ClassNotFoundException e) {
                throw new SQLException("Driver MySQL introuvable : " + e.getMessage());
            }
        }
        return connection;
    }

    /** Ferme la connexion proprement. */
    public static synchronized void close() {
        if (connection != null) {
            try { connection.close(); System.out.println("[DB] Connexion MySQL fermée."); }
            catch (SQLException e) { System.err.println("[DB] Fermeture : " + e.getMessage()); }
        }
    }

    /** Teste la connexion au démarrage. Retourne true si OK. */
    public static boolean testConnection() {
        try {
            Connection c = getConnection();
            boolean ok   = c.isValid(3);
            System.out.println("[DB] Test connexion → " + (ok ? "OK" : "ECHEC"));
            return ok;
        } catch (SQLException e) {
            System.err.println("[DB] Test connexion échoué : " + e.getMessage());
            return false;
        }
    }
}