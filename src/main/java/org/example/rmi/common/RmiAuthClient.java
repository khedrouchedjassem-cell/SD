package org.example.rmi.common;

import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.util.List;
import java.util.Map;

/**
 * Wrapper client RMI utilisé par les serveurs SMTP, POP3 et IMAP.
 * Adapté aux nouveaux codes de retour : AUTH_OK:<token>, AUTH_FAILED, USER_NOT_FOUND, INVALID_INPUT
 */
public class RmiAuthClient {

    private final String host;
    private final int    port;
    private AuthService  service;
    private boolean      connected = false;

    public RmiAuthClient(String host, int port) {
        this.host = host;
        this.port = port;
    }

    public boolean connect() {
        try {
            Registry registry = LocateRegistry.getRegistry(host, port);
            service   = (AuthService) registry.lookup(AuthService.SERVICE_NAME);
            connected = true;
            System.out.println("[RMI Client] Connecté à " + host + ":" + port);
            return true;
        } catch (Exception e) {
            connected = false;
            System.err.println("[RMI Client] Connexion échouée : " + e.getMessage());
            return false;
        }
    }

    public boolean isConnected() {
        return connected && service != null;
    }

    /**
     * Authentifie un utilisateur.
     * @return true si AUTH_OK (jeton valide reçu), false dans tous les autres cas.
     */
    public boolean authenticate(String username, String password) {
        if (!isConnected()) return false;
        try {
            String result = service.authenticate(username, password);
            System.out.println("[RMI Client] authenticate(" + username + ") → " + result);
            return result != null && result.startsWith("AUTH_OK:");
        } catch (Exception e) {
            System.err.println("[RMI Client] authenticate error: " + e.getMessage());
            connected = false;
            return false;
        }
    }

    /**
     * Authentifie et retourne le code complet (pour journalisation).
     * Codes : "AUTH_OK:<token>", "AUTH_FAILED", "USER_NOT_FOUND", "INVALID_INPUT"
     */
    public String authenticateWithCode(String username, String password) {
        if (!isConnected()) return "RMI_UNAVAILABLE";
        try {
            return service.authenticate(username, password);
        } catch (Exception e) {
            connected = false;
            return "RMI_ERROR";
        }
    }

    /**
     * Valide un jeton de session.
     * @return true si TOKEN_VALID.
     */
    public boolean validateToken(String token) {
        if (!isConnected()) return false;
        try {
            String result = service.validateToken(token);
            return result != null && result.startsWith("TOKEN_VALID:");
        } catch (Exception e) {
            connected = false;
            return false;
        }
    }

    public boolean userExists(String username) {
        if (!isConnected()) return false;
        try {
            return service.userExists(username);
        } catch (Exception e) {
            connected = false;
            return false;
        }
    }

    public boolean createUser(String username, String password, String email) {
        if (!isConnected()) return false;
        try { return service.createUser(username, password, email); }
        catch (Exception e) { return false; }
    }

    public boolean updateUser(String username, String newPassword, String newEmail) {
        if (!isConnected()) return false;
        try { return service.updateUser(username, newPassword, newEmail); }
        catch (Exception e) { return false; }
    }

    public boolean deleteUser(String username) {
        if (!isConnected()) return false;
        try { return service.deleteUser(username); }
        catch (Exception e) { return false; }
    }

    public List<Map<String, String>> listUsers() {
        if (!isConnected()) return List.of();
        try { return service.listUsers(); }
        catch (Exception e) { return List.of(); }
    }
}