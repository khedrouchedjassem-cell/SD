package org.example.rmi.common;

import java.rmi.Remote;
import java.rmi.RemoteException;
import java.util.List;
import java.util.Map;

/**
 * Interface RMI distante pour le service d'authentification.
 */
public interface AuthService extends Remote {

    String SERVICE_NAME = "AuthService";

    /**
     * Vérifie les identifiants d'un utilisateur.
     * Retourne :
     *   "AUTH_OK:<token>"      → identifiants valides, jeton de session inclus
     *   "AUTH_FAILED"          → mot de passe incorrect
     *   "USER_NOT_FOUND"       → utilisateur inexistant
     *   "INVALID_INPUT"        → champs vides ou null
     */
    String authenticate(String username, String password) throws RemoteException;

    /**
     * Valide un jeton de session.
     * Retourne :
     *   "TOKEN_VALID:<username>" → jeton actif
     *   "TOKEN_EXPIRED"          → jeton expiré (supprimé)
     *   "TOKEN_NOT_FOUND"        → jeton inconnu
     */
    String validateToken(String token) throws RemoteException;

    /**
     * Vérifie l'existence d'un utilisateur (sans vérifier le mot de passe).
     * Utilisé par SMTP pour valider l'expéditeur.
     */
    boolean userExists(String username) throws RemoteException;

    /**
     * Crée un nouveau compte utilisateur.
     * @return true si créé, false si le username existe déjà.
     */
    boolean createUser(String username, String password, String email) throws RemoteException;

    /**
     * Met à jour le mot de passe et/ou l'email d'un utilisateur existant.
     * @return true si mis à jour, false si l'utilisateur n'existe pas.
     */
    boolean updateUser(String username, String newPassword, String newEmail) throws RemoteException;

    /**
     * Supprime un compte utilisateur et invalide ses jetons de session.
     * @return true si supprimé, false si l'utilisateur n'existait pas.
     */
    boolean deleteUser(String username) throws RemoteException;

    /**
     * Retourne la liste des utilisateurs (sans mots de passe).
     * Chaque Map contient : "username", "email", "createdAt".
     */
    List<Map<String, String>> listUsers() throws RemoteException;
}