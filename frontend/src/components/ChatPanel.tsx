import { useEffect, useRef, useState } from 'react';
import type { SocialEvent } from '../api/types';

/** Ephemeral chat: messages only live in this tab's memory (and briefly in Kafka), never in the database. */
export function ChatPanel({ messages, onSend, myUserId }: {
  messages: SocialEvent[];
  onSend(text: string): void;
  myUserId?: string;
}) {
  const [text, setText] = useState('');
  const list = useRef<HTMLUListElement>(null);

  useEffect(() => {
    list.current?.scrollTo({ top: list.current.scrollHeight });
  }, [messages.length]);

  const send = () => {
    const t = text.trim();
    if (!t) return;
    onSend(t);
    setText('');
  };

  return (
    <div className="panel chat" data-testid="chat">
      <h3>Chat</h3>
      <ul ref={list}>
        {messages.length === 0 && <li className="muted small">No messages yet. Say hi!</li>}
        {messages.map((m) => (
          <li key={m.id} className={m.userId === myUserId ? 'mine' : ''}>
            <strong>{m.name}</strong> {m.text}
          </li>
        ))}
      </ul>
      <div className="chat-input">
        <input value={text} maxLength={500} placeholder="Type a message…" aria-label="Chat message"
               onChange={(e) => setText(e.target.value)} onKeyDown={(e) => e.key === 'Enter' && send()} />
        <button onClick={send}>Send</button>
      </div>
    </div>
  );
}
