import React, { useState } from 'react';
import { Globe, Save } from 'lucide-react';
import { useAuth } from '../context/AuthContext';

export default function SettingsPage() {
  const { baseUrl, updateBaseUrl } = useAuth();
  const [url, setUrl] = useState(baseUrl);

  const handleSave = (e) => {
    e.preventDefault();
    updateBaseUrl(url);
  };

  return (
    <div className="space-y-6 max-w-2xl">
      <div>
        <h1 className="text-2xl font-extrabold text-slate-900">Settings</h1>
        <p className="text-sm text-slate-500">
          Configure your dynamic Spring Boot backend URL for all API calls
        </p>
      </div>

      <form onSubmit={handleSave} className="card-surface p-6 space-y-4">
        <div className="flex items-center gap-2 font-bold text-slate-900">
          <Globe className="h-5 w-5 text-blue-600" />
          Backend Base URL
        </div>
        <input
          type="url"
          className="input-field font-mono text-sm"
          value={url}
          onChange={(e) => setUrl(e.target.value)}
          required
        />
        <button type="submit" className="btn-primary">
          <Save className="h-4 w-4" /> Save Backend URL
        </button>
      </form>
    </div>
  );
}
