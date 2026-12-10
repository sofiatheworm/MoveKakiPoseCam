import React from 'react'
import ReactDOM from 'react-dom/client'
import App from './App'
import './index.css'
import { setupDatabase } from './setupDatabase'

ReactDOM.createRoot(document.getElementById('root')!).render(
    <React.StrictMode>
        <App />
    </React.StrictMode>,
)

// TEMPORARY: builds the database. Remove after it has run once.
setupDatabase().catch(e => console.error('[Setup] Failed:', e))