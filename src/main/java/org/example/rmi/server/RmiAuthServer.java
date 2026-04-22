package org.example.rmi.server;

import org.example.rmi.common.AuthService;

import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;

/**
 * Lance le serveur RMI d'authentification.
 * - Crée le registre RMI sur le port 1099
 * - Instancie et bind AuthServiceImpl
 * - Charge/crée le fichier users.json
 *
 * Lancement : java org.example.rmi.server.RmiAuthServer
 */
public class RmiAuthServer {

    public static void main(String[] args) {
        try {
            System.out.println("=== RMI Authentication Server ===");

            // Créer le registre RMI sur le port 1099
            Registry registry = LocateRegistry.createRegistry(1099);
            System.out.println("RMI Registry started on port 1099");

            // Instancier et enregistrer le service
            AuthServiceImpl service = new AuthServiceImpl();
            registry.rebind(AuthService.SERVICE_NAME, service);

            System.out.println("AuthService bound as '" + AuthService.SERVICE_NAME + "'");
            System.out.println("Server ready. Waiting for connections...");
            System.out.println("Users file: users.json");
            System.out.println("Press Ctrl+C to stop.");

            // Garder le serveur actif
            Thread.currentThread().join();

        } catch (Exception e) {
            System.err.println("RMI Server error: " + e.getMessage());
            e.printStackTrace();
        }
    }
}