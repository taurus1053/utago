import React from 'react'
import ReactDOM from 'react-dom/client'
import './i18n'
import './theme'
import App from './App.jsx'
import './index.css'
import './styles/dark.css'

ReactDOM.createRoot(document.getElementById('root')).render(
  <React.StrictMode>
    <App />
  </React.StrictMode>,
)
