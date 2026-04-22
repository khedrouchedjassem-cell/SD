package org.example.webclient;

import jakarta.mail.*;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.search.FlagTerm;

import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

public class MailService {

    private final String HOST = "localhost";

    public boolean testLogin(String username, String password) {
        try {
            Store store = getImapStore(username, password);
            store.close();
            return true;
        } catch (Exception e) {
            e.printStackTrace();
            return false;
        }
    }

    public void sendEmail(String from, String to, String subject, String body) throws MessagingException {
        Properties props = new Properties();
        props.put("mail.smtp.host", HOST);
        props.put("mail.smtp.port", "25");
        props.put("mail.smtp.auth", "false");

        Session session = Session.getInstance(props);

        Message message = new MimeMessage(session);
        message.setFrom(new InternetAddress(from + "@localhost"));
        message.setRecipients(Message.RecipientType.TO, InternetAddress.parse(to + "@localhost"));
        message.setSubject(subject);
        message.setText(body);

        Transport.send(message);
        System.out.println("Email sent successfully via SMTP from " + from + " to " + to);
    }

    public List<EmailDto> fetchEmails(String username, String password) throws MessagingException {
        Store store = getImapStore(username, password);
        Folder inbox = store.getFolder("INBOX");
        inbox.open(Folder.READ_WRITE);

        Message[] messages = inbox.getMessages();
        List<EmailDto> result = new ArrayList<>();

        for (int i = messages.length - 1; i >= 0; i--) {
            Message msg = messages[i];
            EmailDto dto = new EmailDto();
            dto.id = msg.getMessageNumber();
            
            Address[] froms = msg.getFrom();
            dto.sender = (froms != null && froms.length > 0) ? froms[0].toString() : "Unknown";
            dto.subject = msg.getSubject() != null ? msg.getSubject() : "(No subject)";
            dto.isRead = msg.isSet(Flags.Flag.SEEN);
            
            try {
                Object content = msg.getContent();
                if (content instanceof String) {
                    dto.content = (String) content;
                } else {
                    dto.content = content.toString();
                }
            } catch (Exception e) {
                dto.content = "Error reading content";
            }
            
            result.add(dto);
        }

        inbox.close(false);
        store.close();
        return result;
    }

    public void deleteEmail(String username, String password, int messageNumber) throws MessagingException {
        Store store = getImapStore(username, password);
        Folder inbox = store.getFolder("INBOX");
        inbox.open(Folder.READ_WRITE);

        Message msg = inbox.getMessage(messageNumber);
        msg.setFlag(Flags.Flag.DELETED, true);
        
        // Expunge will actually delete it
        inbox.close(true);
        store.close();
    }

    public void markAsRead(String username, String password, int messageNumber) throws MessagingException {
        Store store = getImapStore(username, password);
        Folder inbox = store.getFolder("INBOX");
        inbox.open(Folder.READ_WRITE);

        Message msg = inbox.getMessage(messageNumber);
        msg.setFlag(Flags.Flag.SEEN, true);

        inbox.close(false);
        store.close();
    }

    private Store getImapStore(String username, String password) throws MessagingException {
        Properties props = new Properties();
        props.put("mail.store.protocol", "imap");
        props.put("mail.imap.host", HOST);
        props.put("mail.imap.port", "143");
        // Désactiver TLS pour nos tests locaux
        props.put("mail.imap.starttls.enable", "false");

        Session session = Session.getInstance(props);
        Store store = session.getStore("imap");
        // On connecte sans le @localhost car nos serveurs l'enlèveront dans ImapServer mais JavaMail 
        // a besoin de le passer.
        store.connect(HOST, username, password);
        return store;
    }

    public static class EmailDto {
        public int id;
        public String sender;
        public String subject;
        public String content;
        public boolean isRead;
    }
}
