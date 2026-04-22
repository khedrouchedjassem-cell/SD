package org.example.rmi.admin;

import org.example.rmi.common.RmiAuthClient;

import java.util.List;
import java.util.Map;
import java.util.Scanner;

/**
 * Client CLI d'administration RMI.
 * Permet de gérer les comptes utilisateurs depuis la ligne de commande.
 *
 * Utilisation : java org.example.rmi.admin.AdminCLI [host] [port]
 */
public class AdminCLI {

    private static RmiAuthClient client;
    private static final Scanner sc = new Scanner(System.in);

    public static void main(String[] args) {
        String host = args.length > 0 ? args[0] : "localhost";
        int    port = args.length > 1 ? Integer.parseInt(args[1]) : 1099;

        System.out.println("╔══════════════════════════════════════╗");
        System.out.println("║   Client Admin RMI — Ligne de commande ║");
        System.out.println("╚══════════════════════════════════════╝");
        System.out.println("Connexion à " + host + ":" + port + " ...");

        client = new RmiAuthClient(host, port);
        if (!client.connect()) {
            System.err.println("Erreur : impossible de se connecter au serveur RMI.");
            System.err.println("Vérifiez que RmiAuthServer est démarré sur " + host + ":" + port);
            System.exit(1);
        }
        System.out.println("✓ Connecté.\n");

        boolean running = true;
        while (running) {
            printMenu();
            String choice = sc.nextLine().trim();
            switch (choice) {
                case "1": listUsers();   break;
                case "2": addUser();     break;
                case "3": updateUser();  break;
                case "4": deleteUser();  break;
                case "5": testAuth();    break;
                case "0": running = false; break;
                default : System.out.println("Choix invalide.\n"); break;
            }
        }
        System.out.println("Au revoir.");
    }

    // ── Menu ──────────────────────────────────────────────────────
    private static void printMenu() {
        System.out.println("─────────────────────────────────────────");
        System.out.println(" 1. Lister les utilisateurs");
        System.out.println(" 2. Ajouter un utilisateur");
        System.out.println(" 3. Modifier un utilisateur");
        System.out.println(" 4. Supprimer un utilisateur");
        System.out.println(" 5. Tester l'authentification");
        System.out.println(" 0. Quitter");
        System.out.println("─────────────────────────────────────────");
        System.out.print("Votre choix : ");
    }

    // ── Actions ───────────────────────────────────────────────────
    private static void listUsers() {
        List<Map<String, String>> users = client.listUsers();
        if (users.isEmpty()) {
            System.out.println("Aucun utilisateur enregistré.\n");
            return;
        }
        System.out.println("\n┌─────────────────┬───────────────────────────┬──────────────────────────┐");
        System.out.printf( "│ %-15s │ %-25s │ %-24s │%n", "Utilisateur", "Email", "Créé le");
        System.out.println("├─────────────────┼───────────────────────────┼──────────────────────────┤");
        for (Map<String, String> u : users) {
            System.out.printf("│ %-15s │ %-25s │ %-24s │%n",
                    u.getOrDefault("username",  ""),
                    u.getOrDefault("email",     ""),
                    u.getOrDefault("createdAt", "").replace("T", " ").substring(0, Math.min(19, u.getOrDefault("createdAt","").length())));
        }
        System.out.println("└─────────────────┴───────────────────────────┴──────────────────────────┘");
        System.out.println(users.size() + " utilisateur(s).\n");
    }

    private static void addUser() {
        System.out.print("Nom d'utilisateur : "); String u = sc.nextLine().trim();
        System.out.print("Mot de passe      : "); String p = sc.nextLine().trim();
        System.out.print("Email             : "); String e = sc.nextLine().trim();
        if (u.isEmpty() || p.isEmpty()) { System.out.println("Nom et mot de passe obligatoires.\n"); return; }
        if (client.createUser(u, p, e)) System.out.println("✓ Utilisateur '" + u + "' créé.\n");
        else                             System.out.println("✗ Échec : '" + u + "' existe peut-être déjà.\n");
    }

    private static void updateUser() {
        System.out.print("Nom d'utilisateur à modifier : "); String u = sc.nextLine().trim();
        System.out.print("Nouveau mot de passe (vide = inchangé) : "); String p = sc.nextLine().trim();
        System.out.print("Nouvel email         (vide = inchangé) : "); String e = sc.nextLine().trim();
        if (client.updateUser(u, p, e)) System.out.println("✓ Utilisateur '" + u + "' modifié.\n");
        else                             System.out.println("✗ Échec : utilisateur '" + u + "' introuvable.\n");
    }

    private static void deleteUser() {
        System.out.print("Nom d'utilisateur à supprimer : "); String u = sc.nextLine().trim();
        System.out.print("Confirmer la suppression de '" + u + "' ? (oui/non) : ");
        if (!"oui".equalsIgnoreCase(sc.nextLine().trim())) { System.out.println("Annulé.\n"); return; }
        if (client.deleteUser(u)) System.out.println("✓ Utilisateur '" + u + "' supprimé.\n");
        else                       System.out.println("✗ Échec : utilisateur '" + u + "' introuvable.\n");
    }

    private static void testAuth() {
        System.out.print("Nom d'utilisateur : "); String u = sc.nextLine().trim();
        System.out.print("Mot de passe      : "); String p = sc.nextLine().trim();
        String result = client.authenticateWithCode(u, p);
        System.out.println("Résultat : " + result);
        if (result.startsWith("AUTH_OK:")) {
            String token = result.substring(8);
            System.out.println("✓ Authentification réussie");
            System.out.println("  Jeton : " + token);
            // Valider le jeton reçu
            System.out.println("  Validation du jeton : " + (client.validateToken(token) ? "VALIDE" : "INVALIDE"));
        } else {
            switch (result) {
                case "AUTH_FAILED"    : System.out.println("✗ Mot de passe incorrect");    break;
                case "USER_NOT_FOUND" : System.out.println("✗ Utilisateur inexistant");    break;
                case "INVALID_INPUT"  : System.out.println("✗ Saisie invalide (vide)");    break;
                default               : System.out.println("✗ Erreur : " + result);        break;
            }
        }
        System.out.println();
    }
}