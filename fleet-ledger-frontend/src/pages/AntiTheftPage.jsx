import React, { useEffect, useState } from 'react';
import { ShieldCheck, Save, MessageSquareWarning } from 'lucide-react';
import { ownerApi } from '../api/client';
import { useAuth } from '../context/AuthContext';

export default function AntiTheftPage() {
  const { showToast } = useAuth();
  const [settings, setSettings] = useState({
    duplicateTollWindowMinutes: 15,
    lowFastagThreshold: 5000,
    mileageDropPercent: 15,
    voiceFlagThreshold: 1000,
  });
  const [smsText, setSmsText] = useState(
    'TXN: BPCL KalkaJi - ₹450.00 - 12/10 08:15 - FASTag bal: ₹5450.00 - HR26DK9832'
  );
  const [simLogs, setSimLogs] = useState([
    { ts: '12/10 08:15:12', plate: 'HR26DK9832', amt: '₹450.00', plaza: 'BPCL KalkaJi', status: 'Normal Logging' },
    { ts: '12/09 14:20:45', plate: 'HR26DK9832', amt: '₹950.00', plaza: 'Jaipur Highway', status: 'Alert Sent' },
  ]);

  useEffect(() => {
    ownerApi
      .getAntiTheft()
      .then((res) => {
        if (res) {
          setSettings({
            duplicateTollWindowMinutes: res.duplicateTollWindowMinutes ?? 15,
            lowFastagThreshold: res.lowFastagThreshold ?? 5000,
            mileageDropPercent: res.mileageDropPercent ?? 15,
            voiceFlagThreshold: res.voiceFlagThreshold ?? 1000,
          });
        }
      })
      .catch(() => {});
  }, []);

  const handleSave = async () => {
    try {
      await ownerApi.updateAntiTheft(settings);
      showToast('Anti-theft rules saved!');
    } catch (err) {
      showToast(err.message, 'error');
    }
  };

  const handleSimulate = () => {
    const match = smsText.match(/₹\s?(\d+(?:\.\d+)?)/);
    const amt = match ? `₹${match[1]}` : '₹0.00';
    setSimLogs((prev) => [
      {
        ts: new Date().toLocaleTimeString(),
        plate: 'SIMULATED',
        amt,
        plaza: smsText.slice(0, 22),
        status: 'Logged via Rule Engine',
      },
      ...prev,
    ]);
    showToast('Simulated FASTag SMS parsed');
  };

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-extrabold text-slate-900">Anti-Theft & FASTag Rules</h1>
        <p className="text-sm text-slate-500">
          Configure automated fraud alerts for duplicate tolls, low FASTag, and mileage drops
        </p>
      </div>

      <div className="card-surface p-6 space-y-6">
        <div className="flex items-center justify-between">
          <h2 className="text-lg font-bold flex items-center gap-2">
            <ShieldCheck className="h-5 w-5 text-blue-600" /> Anti-Theft Rule Engine
          </h2>
          <button onClick={handleSave} className="btn-primary">
            <Save className="h-4 w-4" /> Save Rules
          </button>
        </div>

        <div className="grid grid-cols-1 md:grid-cols-2 gap-6">
          <div>
            <label className="flex justify-between text-sm font-semibold text-slate-700 mb-2">
              <span>Toll Duplicate Cooldown Window</span>
              <span className="text-blue-600">{settings.duplicateTollWindowMinutes} mins</span>
            </label>
            <input
              type="range"
              min="5"
              max="120"
              className="w-full accent-blue-600"
              value={settings.duplicateTollWindowMinutes}
              onChange={(e) =>
                setSettings({ ...settings, duplicateTollWindowMinutes: Number(e.target.value) })
              }
            />
          </div>
          <div>
            <label className="flex justify-between text-sm font-semibold text-slate-700 mb-2">
              <span>Low FASTag Balance Alert Threshold</span>
              <span className="text-blue-600">₹{settings.lowFastagThreshold}</span>
            </label>
            <input
              type="range"
              min="500"
              max="20000"
              step="500"
              className="w-full accent-blue-600"
              value={settings.lowFastagThreshold}
              onChange={(e) =>
                setSettings({ ...settings, lowFastagThreshold: Number(e.target.value) })
              }
            />
          </div>
          <div>
            <label className="flex justify-between text-sm font-semibold text-slate-700 mb-2">
              <span>Max Mileage Drop (%)</span>
              <span className="text-blue-600">{settings.mileageDropPercent}%</span>
            </label>
            <input
              type="range"
              min="5"
              max="50"
              className="w-full accent-blue-600"
              value={settings.mileageDropPercent}
              onChange={(e) =>
                setSettings({ ...settings, mileageDropPercent: Number(e.target.value) })
              }
            />
          </div>
          <div>
            <label className="flex justify-between text-sm font-semibold text-slate-700 mb-2">
              <span>Voice Expense Flag Threshold</span>
              <span className="text-blue-600">₹{settings.voiceFlagThreshold}</span>
            </label>
            <input
              type="range"
              min="200"
              max="10000"
              step="100"
              className="w-full accent-blue-600"
              value={settings.voiceFlagThreshold}
              onChange={(e) =>
                setSettings({ ...settings, voiceFlagThreshold: Number(e.target.value) })
              }
            />
          </div>
        </div>
      </div>

      <div className="card-surface p-6 grid grid-cols-1 lg:grid-cols-12 gap-6">
        <div className="lg:col-span-5 space-y-3">
          <h3 className="text-base font-bold flex items-center gap-2">
            <MessageSquareWarning className="h-5 w-5 text-amber-600" />
            FASTag SMS Auto-Forwarding Simulator
          </h3>
          <textarea
            rows={4}
            className="input-field font-mono text-xs"
            value={smsText}
            onChange={(e) => setSmsText(e.target.value)}
          />
          <button onClick={handleSimulate} className="btn-primary w-full">
            Simulate Forwarding
          </button>
        </div>

        <div className="lg:col-span-7 overflow-x-auto">
          <h3 className="text-base font-bold mb-3">Simulation Log</h3>
          <table className="w-full text-xs text-left">
            <thead className="bg-slate-50 text-slate-600 uppercase">
              <tr>
                <th className="px-3 py-2">Timestamp</th>
                <th className="px-3 py-2">Plate</th>
                <th className="px-3 py-2">Amount</th>
                <th className="px-3 py-2">Plaza</th>
                <th className="px-3 py-2">Status</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {simLogs.map((l, idx) => (
                <tr key={idx}>
                  <td className="px-3 py-2">{l.ts}</td>
                  <td className="px-3 py-2 font-semibold">{l.plate}</td>
                  <td className="px-3 py-2 font-bold">{l.amt}</td>
                  <td className="px-3 py-2">{l.plaza}</td>
                  <td className="px-3 py-2">
                    <span className="px-2 py-0.5 rounded-full bg-emerald-50 text-emerald-700 font-semibold">
                      {l.status}
                    </span>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
}
