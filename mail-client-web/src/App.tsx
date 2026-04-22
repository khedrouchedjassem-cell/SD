import React, { useState } from 'react';
import { Mail, Search, Menu, Send, Inbox, File, Users, Settings, LogOut, Plus } from 'lucide-react';
import './index.css';

interface Email {
  id: number;
  sender: string;
  subject: string;
  content: string;
  isRead: boolean;
}

interface UserDto {
  username: string;
  email: string;
  isActive: boolean;
}

const API_URL = 'http://localhost:8080/api';

export default function App() {
  const [isAuthenticated, setIsAuthenticated] = useState(false);
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  
  const [currentView, setCurrentView] = useState<'inbox' | 'users'>('inbox');
  const [emails, setEmails] = useState<Email[]>([]);
  const [userList, setUserList] = useState<UserDto[]>([]);
  
  const [isComposeOpen, setIsComposeOpen] = useState(false);
  const [composeTo, setComposeTo] = useState('');
  const [composeSubject, setComposeSubject] = useState('');
  const [composeBody, setComposeBody] = useState('');

  const [expandedEmail, setExpandedEmail] = useState<number | null>(null);

  const handleLogin = async (e: React.FormEvent) => {
    e.preventDefault();
    try {
      const res = await fetch(`${API_URL}/auth`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ username, password })
      });
      if (res.ok) {
        setIsAuthenticated(true);
        loadEmails(username, password);
      } else {
        alert('Invalid credentials');
      }
    } catch (err) {
      alert('Error connecting to backend');
    }
  };

  const loadEmails = async (u: string, p: string) => {
    try {
      const res = await fetch(`${API_URL}/emails`, {
        headers: { 'X-User': u, 'X-Password': p }
      });
      if (res.ok) {
        const data = await res.json();
        setEmails(data);
      }
    } catch(err) {
      console.error(err);
    }
  };

  const loadUsers = async () => {
    try {
      const res = await fetch(`${API_URL}/users`);
      if (res.ok) {
        setUserList(await res.json());
      }
    } catch(err) {
      console.error(err);
    }
  };

  const sendEmail = async () => {
    try {
      const res = await fetch(`${API_URL}/emails/send`, {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          'X-User': username,
          'X-Password': password
        },
        body: JSON.stringify({ to: composeTo, subject: composeSubject, content: composeBody })
      });
      if (res.ok) {
        setIsComposeOpen(false);
        setComposeTo('');
        setComposeSubject('');
        setComposeBody('');
        alert('Email sent !');
      }
    } catch(err) {
      alert('Failed to send email');
    }
  };

  const deleteEmail = async (id: number) => {
    try {
      await fetch(`${API_URL}/emails/${id}`, {
        method: 'DELETE',
        headers: { 'X-User': username, 'X-Password': password }
      });
      loadEmails(username, password);
    } catch(err) {
      console.error(err);
    }
  };

  const markAsRead = async (id: number) => {
    try {
      await fetch(`${API_URL}/emails/${id}/read`, {
        method: 'PUT',
        headers: { 'X-User': username, 'X-Password': password }
      });
      loadEmails(username, password);
    } catch(err) {
      console.error(err);
    }
  };

  if (!isAuthenticated) {
    return (
      <div className="login-screen">
        <form className="login-card" onSubmit={handleLogin}>
          <div className="flex items-center gap-2" style={{ marginBottom: 24 }}>
            <Mail size={32} color="#1a73e8" />
            <h1 className="text-h1">WebMail</h1>
          </div>
          <p className="text-body text-muted" style={{ marginBottom: 24 }}>Connexion IMAP/SMTP</p>
          <input className="login-input" placeholder="Username (ex: user1)" value={username} onChange={e=>setUsername(e.target.value)} required />
          <input className="login-input" type="password" placeholder="Password" value={password} onChange={e=>setPassword(e.target.value)} required />
          <div style={{ marginTop: 32, width: '100%', display: 'flex', justifyContent: 'flex-end' }}>
            <button className="btn primary" type="submit">Suivant</button>
          </div>
        </form>
      </div>
    );
  }

  return (
    <>
      <header className="app-header">
        <div className="flex items-center gap-4">
          <button className="btn" style={{ padding: 8 }}><Menu size={24} /></button>
          <div className="flex items-center gap-2">
            <Mail size={28} color="#1a73e8" />
            <span style={{ fontSize: 22, color: 'var(--text-muted)', fontWeight: 500 }}>Gmail</span>
          </div>
        </div>
        <div className="search-bar">
          <Search size={20} color="#5f6368" />
          <input placeholder="Search in mails" />
        </div>
        <div className="flex items-center gap-4">
          <span className="text-body">{username}@localhost</span>
          <button className="btn" onClick={() => setIsAuthenticated(false)}><LogOut size={20} /></button>
        </div>
      </header>

      <div className="main-container">
        <nav className="sidebar">
          <button className="compose-btn" onClick={() => setIsComposeOpen(true)}>
            <Plus size={24} color="#1a73e8" />
            Nouveau message
          </button>
          <div className={`nav-item ${currentView === 'inbox' ? 'active' : ''}`} onClick={() => { setCurrentView('inbox'); loadEmails(username, password); }}>
            <Inbox size={20} /> Boîte de réception
          </div>
          <div className="nav-item">
            <Send size={20} /> Messages envoyés
          </div>
          <div className={`nav-item ${currentView === 'users' ? 'active' : ''}`} onClick={() => { setCurrentView('users'); loadUsers(); }}>
            <Users size={20} /> Utilisateurs
          </div>
        </nav>

        {currentView === 'inbox' && (
          <main className="inbox-panel">
            <div className="email-list">
              {emails.map(email => (
                <div key={email.id}>
                  <div className={`email-row ${email.isRead ? 'read' : 'unread'}`} onClick={() => {
                    if (!email.isRead) markAsRead(email.id);
                    setExpandedEmail(expandedEmail === email.id ? null : email.id);
                  }}>
                    <div className="email-sender">{email.sender}</div>
                    <div className="email-subject">
                      <span>{email.subject}</span>
                      <span className="email-snippet">- {email.content.substring(0, 40)}...</span>
                    </div>
                  </div>
                  {expandedEmail === email.id && (
                    <div style={{ padding: '24px 72px', background: 'white', borderBottom: '1px solid #f1f3f4' }}>
                      <div className="flex justify-between" style={{ marginBottom: 16 }}>
                        <h2 style={{ fontSize: 22 }}>{email.subject}</h2>
                        <button className="btn danger" onClick={() => deleteEmail(email.id)}>Supprimer</button>
                      </div>
                      <p style={{ whiteSpace: 'pre-wrap', color: '#202124' }}>{email.content}</p>
                    </div>
                  )}
                </div>
              ))}
            </div>
          </main>
        )}

        {currentView === 'users' && (
          <main className="inbox-panel" style={{ padding: 24, background: 'white' }}>
            <h2 className="text-h1" style={{ marginBottom: 24 }}>Gestion des utilisateurs</h2>
            <div style={{ display: 'grid', gap: 16 }}>
              {userList.map(u => (
                <div key={u.username} className="flex justify-between items-center" style={{ padding: 16, border: '1px solid #dadce0', borderRadius: 8 }}>
                  <div>
                    <div style={{ fontSize: 16, fontWeight: 500 }}>{u.username}</div>
                    <div className="text-small">{u.email}</div>
                  </div>
                  <button className="btn danger" onClick={async () => {
                    await fetch(`${API_URL}/users/${u.username}`, { method: 'DELETE' });
                    loadUsers();
                  }}>Supprimer</button>
                </div>
              ))}
            </div>
            
            <div style={{ marginTop: 32, padding: 16, border: '1px solid #dadce0', borderRadius: 8 }}>
              <h3 style={{ marginBottom: 16 }}>Créer un utilisateur</h3>
              <form className="flex gap-4" onSubmit={async (e) => {
                e.preventDefault();
                const u = (e.target as any).u.value;
                const p = (e.target as any).p.value;
                await fetch(`${API_URL}/users`, {
                  method: 'POST',
                  headers: { 'Content-Type': 'application/json' },
                  body: JSON.stringify({ username: u, password: p })
                });
                (e.target as any).reset();
                loadUsers();
              }}>
                <input name="u" className="login-input" style={{ marginTop: 0 }} placeholder="Username" required />
                <input name="p" type="password" className="login-input" style={{ marginTop: 0 }} placeholder="Password" required />
                <button type="submit" className="btn primary">Créer</button>
              </form>
            </div>
          </main>
        )}
      </div>

      {isComposeOpen && (
        <div className="compose-modal">
          <div className="compose-header">
            Nouveau message
            <button className="btn" style={{ padding: 4 }} onClick={() => setIsComposeOpen(false)}>X</button>
          </div>
          <div className="compose-body">
            <input className="compose-input" placeholder="À" value={composeTo} onChange={e=>setComposeTo(e.target.value)} />
            <input className="compose-input" placeholder="Objet" value={composeSubject} onChange={e=>setComposeSubject(e.target.value)} />
            <textarea className="compose-textarea" value={composeBody} onChange={e=>setComposeBody(e.target.value)} />
          </div>
          <div className="compose-footer">
            <button className="btn primary" style={{ borderRadius: 24, padding: '8px 24px' }} onClick={sendEmail}>Envoyer</button>
            <button className="btn" onClick={() => setIsComposeOpen(false)}>
              <File size={20} />
            </button>
          </div>
        </div>
      )}
    </>
  );
}
