package org.example.rmi.server;

import org.example.rmi.common.AuthService;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.rmi.RemoteException;
import java.rmi.server.UnicastRemoteObject;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * Implémentation du service RMI d'authentification.
 *
 * Fonctionnalités :
 *  - Stockage persistant dans users.json (username, mot de passe SHA-256, email, createdAt)
 *  - Stockage des jetons de session actifs dans tokens.json (UUID → username, expiry)
 *  - Codes de retour précis : AUTH_OK, AUTH_FAILED, USER_NOT_FOUND, INVALID_INPUT
 *  - Thread-safe via ReentrantReadWriteLock
 */
public class AuthServiceImpl extends UnicastRemoteObject implements AuthService {

    private static final String USERS_FILE  = "users.json";
    private static final String TOKENS_FILE = "tokens.json";
    private static final long   TOKEN_TTL_MS = 30L * 60 * 1000; // 30 minutes

    private final ReentrantReadWriteLock lock         = new ReentrantReadWriteLock();
    private final Map<String, UserRecord>  users       = new LinkedHashMap<>();
    private final Map<String, TokenRecord> tokens      = new LinkedHashMap<>();

    // ── Structures internes ───────────────────────────────────────
    static class UserRecord {
        String username;
        String passwordHash;  // SHA-256 hex
        String email;
        String createdAt;     // ISO-8601

        UserRecord(String username, String passwordHash, String email, String createdAt) {
            this.username     = username;
            this.passwordHash = passwordHash;
            this.email        = email;
            this.createdAt    = createdAt;
        }
    }

    static class TokenRecord {
        String token;
        String username;
        long   expiryMs;     // System.currentTimeMillis() + TTL

        TokenRecord(String token, String username, long expiryMs) {
            this.token    = token;
            this.username = username;
            this.expiryMs = expiryMs;
        }
    }

    // ── Constructeur ──────────────────────────────────────────────
    public AuthServiceImpl() throws RemoteException {
        super();
        loadUsers();
        loadTokens();

        // Comptes de test par défaut si fichier vide
        if (users.isEmpty()) {
            String ts = now();
            users.put("user1", new UserRecord("user1", sha256("password"), "user1@localhost", ts));
            users.put("user2", new UserRecord("user2", sha256("password"), "user2@localhost", ts));
            saveUsers();
            System.out.println("[Auth] Comptes de test créés : user1, user2 (mot de passe : password)");
        }
        System.out.println("[Auth] " + users.size() + " utilisateur(s) chargé(s).");
    }

    // ══════════════════════════════════════════════════════════════
    //  Interface RMI
    // ══════════════════════════════════════════════════════════════

    /**
     * Vérifie les identifiants.
     * Retourne : AUTH_OK:<token>, AUTH_FAILED, USER_NOT_FOUND, INVALID_INPUT
     */
    @Override
    public String authenticate(String username, String password) throws RemoteException {
        if (username == null || username.isEmpty() || password == null || password.isEmpty()) {
            System.out.println("[Auth] authenticate → INVALID_INPUT");
            return "INVALID_INPUT";
        }
        lock.readLock().lock();
        try {
            UserRecord rec = users.get(username);
            if (rec == null) {
                System.out.println("[Auth] authenticate(" + username + ") → USER_NOT_FOUND");
                return "USER_NOT_FOUND";
            }
            if (!rec.passwordHash.equals(sha256(password))) {
                System.out.println("[Auth] authenticate(" + username + ") → AUTH_FAILED");
                return "AUTH_FAILED";
            }
        } finally {
            lock.readLock().unlock();
        }

        // Générer un jeton de session
        String token = UUID.randomUUID().toString();
        long   expiry = System.currentTimeMillis() + TOKEN_TTL_MS;
        lock.writeLock().lock();
        try {
            tokens.put(token, new TokenRecord(token, username, expiry));
            saveTokens();
        } finally {
            lock.writeLock().unlock();
        }
        System.out.println("[Auth] authenticate(" + username + ") → AUTH_OK token=" + token.substring(0,8) + "...");
        return "AUTH_OK:" + token;
    }

    /**
     * Valide un jeton de session (non expiré).
     * Retourne : TOKEN_VALID:<username>, TOKEN_EXPIRED, TOKEN_NOT_FOUND
     */
    @Override
    public String validateToken(String token) throws RemoteException {
        if (token == null || token.isEmpty()) return "TOKEN_NOT_FOUND";
        lock.writeLock().lock();
        try {
            TokenRecord rec = tokens.get(token);
            if (rec == null) return "TOKEN_NOT_FOUND";
            if (System.currentTimeMillis() > rec.expiryMs) {
                tokens.remove(token);
                saveTokens();
                System.out.println("[Auth] validateToken → TOKEN_EXPIRED");
                return "TOKEN_EXPIRED";
            }
            System.out.println("[Auth] validateToken → TOKEN_VALID:" + rec.username);
            return "TOKEN_VALID:" + rec.username;
        } finally {
            lock.writeLock().unlock();
        }
    }

    /** Vérifie l'existence d'un utilisateur (boolean, pour compatibilité serveurs mail). */
    @Override
    public boolean userExists(String username) throws RemoteException {
        lock.readLock().lock();
        try {
            return users.containsKey(username);
        } finally {
            lock.readLock().unlock();
        }
    }

    /** Crée un utilisateur. Retourne false si le nom est déjà pris. */
    @Override
    public boolean createUser(String username, String password, String email) throws RemoteException {
        if (username == null || username.isEmpty() || password == null || password.isEmpty())
            return false;
        lock.writeLock().lock();
        try {
            if (users.containsKey(username)) return false;
            if (email == null || email.isEmpty()) email = username + "@localhost";
            users.put(username, new UserRecord(username, sha256(password), email, now()));
            saveUsers();
            new File("mailserver/" + username).mkdirs();
            System.out.println("[Auth] createUser(" + username + ") → OK");
            return true;
        } finally {
            lock.writeLock().unlock();
        }
    }

    /** Met à jour le mot de passe et/ou l'email d'un utilisateur. */
    @Override
    public boolean updateUser(String username, String newPassword, String newEmail) throws RemoteException {
        lock.writeLock().lock();
        try {
            UserRecord rec = users.get(username);
            if (rec == null) return false;
            if (newPassword != null && !newPassword.isEmpty()) rec.passwordHash = sha256(newPassword);
            if (newEmail    != null && !newEmail.isEmpty())    rec.email        = newEmail;
            saveUsers();
            System.out.println("[Auth] updateUser(" + username + ") → OK");
            return true;
        } finally {
            lock.writeLock().unlock();
        }
    }

    /** Supprime un utilisateur et invalide ses jetons. */
    @Override
    public boolean deleteUser(String username) throws RemoteException {
        lock.writeLock().lock();
        try {
            if (users.remove(username) == null) return false;
            // Invalider tous les jetons de cet utilisateur
            tokens.entrySet().removeIf(e -> e.getValue().username.equals(username));
            saveUsers();
            saveTokens();
            System.out.println("[Auth] deleteUser(" + username + ") → OK");
            return true;
        } finally {
            lock.writeLock().unlock();
        }
    }

    /** Retourne la liste des utilisateurs sans les mots de passe. */
    @Override
    public List<Map<String, String>> listUsers() throws RemoteException {
        lock.readLock().lock();
        try {
            List<Map<String, String>> result = new ArrayList<>();
            for (UserRecord rec : users.values()) {
                Map<String, String> m = new LinkedHashMap<>();
                m.put("username",  rec.username);
                m.put("email",     rec.email);
                m.put("createdAt", rec.createdAt);
                result.add(m);
            }
            return result;
        } finally {
            lock.readLock().unlock();
        }
    }

    // ══════════════════════════════════════════════════════════════
    //  Persistance users.json
    // ══════════════════════════════════════════════════════════════
    private void saveUsers() {
        try (PrintWriter w = new PrintWriter(new FileWriter(USERS_FILE))) {
            w.println("{");
            w.println("  \"users\": [");
            List<UserRecord> list = new ArrayList<>(users.values());
            for (int i = 0; i < list.size(); i++) {
                UserRecord r  = list.get(i);
                String     cm = i < list.size() - 1 ? "," : "";
                w.printf("    {\"username\":\"%s\",\"password\":\"%s\",\"email\":\"%s\",\"createdAt\":\"%s\"}%s%n",
                        esc(r.username), esc(r.passwordHash), esc(r.email), esc(r.createdAt), cm);
            }
            w.println("  ]");
            w.println("}");
        } catch (IOException e) {
            System.err.println("[Auth] saveUsers error: " + e.getMessage());
        }
    }

    private void loadUsers() {
        File f = new File(USERS_FILE);
        if (!f.exists()) return;
        try {
            String content = new String(Files.readAllBytes(f.toPath()));
            int pos = 0;
            while (true) {
                int start = content.indexOf('{', pos);
                if (start == -1) break;
                int end = content.indexOf('}', start);
                if (end == -1) break;
                String block = content.substring(start + 1, end);
                pos = end + 1;
                if (!block.contains("username")) continue;
                String username  = extractJsonValue(block, "username");
                String password  = extractJsonValue(block, "password");
                String email     = extractJsonValue(block, "email");
                String createdAt = extractJsonValue(block, "createdAt");
                if (username != null && password != null) {
                    users.put(username, new UserRecord(
                            username, password,
                            email     != null ? email     : username + "@localhost",
                            createdAt != null ? createdAt : now()));
                }
            }
        } catch (IOException e) {
            System.err.println("[Auth] loadUsers error: " + e.getMessage());
        }
    }

    // ══════════════════════════════════════════════════════════════
    //  Persistance tokens.json
    // ══════════════════════════════════════════════════════════════
    private void saveTokens() {
        try (PrintWriter w = new PrintWriter(new FileWriter(TOKENS_FILE))) {
            w.println("{");
            w.println("  \"tokens\": [");
            List<TokenRecord> list = new ArrayList<>(tokens.values());
            for (int i = 0; i < list.size(); i++) {
                TokenRecord t  = list.get(i);
                String      cm = i < list.size() - 1 ? "," : "";
                w.printf("    {\"token\":\"%s\",\"username\":\"%s\",\"expiryMs\":%d}%s%n",
                        esc(t.token), esc(t.username), t.expiryMs, cm);
            }
            w.println("  ]");
            w.println("}");
        } catch (IOException e) {
            System.err.println("[Auth] saveTokens error: " + e.getMessage());
        }
    }

    private void loadTokens() {
        File f = new File(TOKENS_FILE);
        if (!f.exists()) return;
        try {
            String content = new String(Files.readAllBytes(f.toPath()));
            int pos = 0;
            long now = System.currentTimeMillis();
            while (true) {
                int start = content.indexOf('{', pos);
                if (start == -1) break;
                int end = content.indexOf('}', start);
                if (end == -1) break;
                String block = content.substring(start + 1, end);
                pos = end + 1;
                if (!block.contains("token")) continue;
                String token    = extractJsonValue(block, "token");
                String username = extractJsonValue(block, "username");
                String expiryMs = extractJsonValue(block, "expiryMs");
                // Note: expiryMs is not quoted in JSON - handle both cases
                if (expiryMs == null) {
                    int eIdx = block.indexOf("expiryMs");
                    if (eIdx >= 0) {
                        int col = block.indexOf(':', eIdx);
                        if (col >= 0) {
                            String rest = block.substring(col + 1).trim();
                            StringBuilder sb = new StringBuilder();
                            for (char c : rest.toCharArray()) {
                                if (Character.isDigit(c)) sb.append(c); else break;
                            }
                            expiryMs = sb.toString();
                        }
                    }
                }
                if (token != null && username != null && expiryMs != null) {
                    long expiry = Long.parseLong(expiryMs);
                    if (expiry > now) // Ne charger que les jetons non expirés
                        tokens.put(token, new TokenRecord(token, username, expiry));
                }
            }
        } catch (Exception e) {
            System.err.println("[Auth] loadTokens error: " + e.getMessage());
        }
    }

    // ══════════════════════════════════════════════════════════════
    //  Utilitaires
    // ══════════════════════════════════════════════════════════════

    /** Hachage SHA-256, retourné en hexadécimal. */
    private static String sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : hash) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            throw new RuntimeException("SHA-256 unavailable", e);
        }
    }

    /** Horodatage ISO-8601 courant. */
    private static String now() {
        return DateTimeFormatter.ISO_INSTANT.format(Instant.now());
    }

    private String extractJsonValue(String json, String key) {
        String search = "\"" + key + "\"";
        int idx = json.indexOf(search);
        if (idx == -1) return null;
        int colon = json.indexOf(':', idx + search.length());
        if (colon == -1) return null;
        int q1 = json.indexOf('"', colon + 1);
        if (q1 == -1) return null;
        int q2 = json.indexOf('"', q1 + 1);
        if (q2 == -1) return null;
        return json.substring(q1 + 1, q2);
    }

    private String esc(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}