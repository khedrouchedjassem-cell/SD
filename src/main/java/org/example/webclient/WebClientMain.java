package org.example.webclient;

import io.javalin.Javalin;
import io.javalin.http.HttpStatus;
import org.example.db.DatabaseManager;

public class WebClientMain {

    public static void main(String[] args) {
        if (!DatabaseManager.testConnection()) {
            System.err.println("Database connection failed. Make sure MySQL is running.");
            return;
        }

        UserService userService = new UserService();
        MailService mailService = new MailService();

        Javalin app = Javalin.create(config -> {
            config.bundledPlugins.enableCors(cors -> {
                cors.addRule(it -> {
                    it.anyHost();
                });
            });
        }).start(8080);

        System.out.println("WebClient Backend API started on port 8080");

        // ── User Management Routes ──
        app.get("/api/users", ctx -> {
            ctx.json(userService.getAllUsers());
        });

        app.post("/api/users", ctx -> {
            UserCreationRequest req = ctx.bodyAsClass(UserCreationRequest.class);
            boolean created = userService.createUser(req.username, req.password);
            if (created) ctx.status(HttpStatus.CREATED).result("User created");
            else ctx.status(HttpStatus.BAD_REQUEST).result("Failed to create user");
        });

        app.delete("/api/users/{username}", ctx -> {
            String username = ctx.pathParam("username");
            boolean deleted = userService.deleteUser(username);
            if (deleted) ctx.status(HttpStatus.OK).result("User deleted");
            else ctx.status(HttpStatus.NOT_FOUND).result("User not found");
        });

        // ── Auth Route ──
        app.post("/api/auth", ctx -> {
            AuthRequest req = ctx.bodyAsClass(AuthRequest.class);
            // On valide avec IMAP
            boolean isValid = mailService.testLogin(req.username, req.password);
            if (isValid) {
                ctx.json(new AuthResponse(true, "Login successful"));
            } else {
                ctx.status(HttpStatus.UNAUTHORIZED).json(new AuthResponse(false, "Invalid credentials"));
            }
        });

        // ── Mail Routes ──
        app.get("/api/emails", ctx -> {
            String user = ctx.header("X-User");
            String pass = ctx.header("X-Password");
            if (user == null || pass == null) {
                ctx.status(HttpStatus.UNAUTHORIZED).result("Missing Auth Headers");
                return;
            }
            try {
                ctx.json(mailService.fetchEmails(user, pass));
            } catch (Exception e) {
                ctx.status(HttpStatus.INTERNAL_SERVER_ERROR).result(e.getMessage());
            }
        });

        app.post("/api/emails/send", ctx -> {
            String user = ctx.header("X-User");
            String pass = ctx.header("X-Password");
            if (user == null || pass == null) {
                ctx.status(HttpStatus.UNAUTHORIZED).result("Missing Auth Headers");
                return;
            }
            SendEmailRequest req = ctx.bodyAsClass(SendEmailRequest.class);
            try {
                // Vérifier d'abord le login
                if (!mailService.testLogin(user, pass)) {
                    ctx.status(HttpStatus.UNAUTHORIZED).result("Invalid credentials");
                    return;
                }
                mailService.sendEmail(user, req.to, req.subject, req.content);
                ctx.status(HttpStatus.OK).result("Sent");
            } catch (Exception e) {
                ctx.status(HttpStatus.INTERNAL_SERVER_ERROR).result(e.getMessage());
            }
        });

        app.delete("/api/emails/{id}", ctx -> {
            String user = ctx.header("X-User");
            String pass = ctx.header("X-Password");
            int id = Integer.parseInt(ctx.pathParam("id"));
            try {
                mailService.deleteEmail(user, pass, id);
                ctx.status(HttpStatus.OK).result("Deleted");
            } catch (Exception e) {
                ctx.status(HttpStatus.INTERNAL_SERVER_ERROR).result(e.getMessage());
            }
        });

        app.put("/api/emails/{id}/read", ctx -> {
            String user = ctx.header("X-User");
            String pass = ctx.header("X-Password");
            int id = Integer.parseInt(ctx.pathParam("id"));
            try {
                mailService.markAsRead(user, pass, id);
                ctx.status(HttpStatus.OK).result("Marked as read");
            } catch (Exception e) {
                ctx.status(HttpStatus.INTERNAL_SERVER_ERROR).result(e.getMessage());
            }
        });
    }

    // DTOs
    public static class UserCreationRequest {
        public String username;
        public String password;
    }

    public static class AuthRequest {
        public String username;
        public String password;
    }

    public static class AuthResponse {
        public boolean success;
        public String message;
        public AuthResponse(boolean s, String m) { this.success = s; this.message = m; }
    }

    public static class SendEmailRequest {
        public String to;
        public String subject;
        public String content;
    }
}
