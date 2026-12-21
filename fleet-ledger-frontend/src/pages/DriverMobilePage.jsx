import React, { useEffect, useState } from 'react';
import {
  Camera,
  IndianRupee,
  Flag,
  MapPin,
  Home,
  Truck,
  ReceiptText,
  User,
  Mic,
  ArrowLeft,
} from 'lucide-react';
import { driverApi } from '../api/client';
import { useAuth } from '../context/AuthContext';

export default function DriverMobilePage() {
  const { showToast } = useAuth();
  const [activeTab, setActiveTab] = useState('home');
  const [trip, setTrip] = useState(null);
  const [expenses, setExpenses] = useState([]);
  const [totalExpense, setTotalExpense] = useState(0);
  const [profile, setProfile] = useState(null);

  const [manualOpen, setManualOpen] = useState(false);
  const [manualForm, setManualForm] = useState({
    category: 'DIESEL',
    amount: '',
    notes: '',
  });
  const [endOdo, setEndOdo] = useState('');
  const [completeOpen, setCompleteOpen] = useState(false);
  const [voiceText, setVoiceText] = useState('diesel 4200 rupees');

  const load = async () => {
    try {
      const [p, t] = await Promise.all([driverApi.getProfile(), driverApi.getActiveTrip()]);
      setProfile(p);
      if (t && t.id) {
        setTrip(t);
        const expData = await driverApi.getTripExpenses(t.id);
        setExpenses(expData.expenses || []);
        setTotalExpense(expData.totalExpense || 0);
      } else {
        setTrip(null);
        setExpenses([]);
      }
    } catch (err) {
      showToast(err.message, 'error');
    }
  };

  useEffect(() => {
    load();
  }, []);

  const handleScanBill = async (file) => {
    if (!file || !trip) return;
    try {
      const scan = await driverApi.scanReceipt(file, trip.id, 'ENGLISH');
      showToast(`Receipt scanned! ID: ${scan.scanId}`);
      await driverApi.confirmExpense({
        scanId: scan.scanId,
        tripId: trip.id,
        category: scan.ocr?.detectedCategory || 'DIESEL',
        paymentMode: 'DRIVER_CASH',
        amount: scan.ocr?.extractedAmount || 0,
        notes: 'Scanned via Driver App',
      });
      load();
    } catch (err) {
      showToast(err.message, 'error');
    }
  };

  const handleManualSubmit = async (e) => {
    e.preventDefault();
    if (!trip) return;
    try {
      await driverApi.addManualExpense({
        tripId: trip.id,
        category: manualForm.category,
        amount: Number(manualForm.amount),
        notes: manualForm.notes,
      });
      showToast('Manual cash expense submitted for owner approval');
      setManualOpen(false);
      setManualForm({ category: 'DIESEL', amount: '', notes: '' });
      load();
    } catch (err) {
      showToast(err.message, 'error');
    }
  };

  const handleVoiceParse = async () => {
    try {
      const res = await driverApi.parseVoiceExpense(voiceText);
      showToast(`Parsed: ${res.parsedCategory} ₹${res.parsedAmount || 0}`);
      setManualForm({
        category: res.parsedCategory || 'DIESEL',
        amount: res.parsedAmount || '',
        notes: voiceText,
      });
      setManualOpen(true);
    } catch (err) {
      showToast(err.message, 'error');
    }
  };

  const handleCompleteTrip = async (e) => {
    e.preventDefault();
    if (!trip) return;
    try {
      const res = await driverApi.completeTrip(trip.id, {
        endOdometer: Number(endOdo || trip.startOdometer || 0),
      });
      showToast(`Trip #${res.tripId} COMPLETED (${res.distanceKm ?? 0} km)`);
      setCompleteOpen(false);
      load();
    } catch (err) {
      showToast(err.message, 'error');
    }
  };

  return (
    <div className="max-w-md mx-auto bg-white rounded-[2rem] shadow-xl border border-slate-200 overflow-hidden min-h-[700px] flex flex-col">
      {/* Top App Bar matching mobile mockup */}
      <div className="px-5 py-4 flex items-center justify-between border-b border-slate-100">
        <span className="text-blue-600 text-sm font-semibold flex items-center gap-1">
          <ArrowLeft className="h-4 w-4" /> Driver
        </span>
        <h2 className="font-bold text-slate-900">
          {trip ? `Active Trip #${trip.id}` : 'No Active Trip'}
        </h2>
        <div className="h-8 w-8 rounded-full bg-slate-100 flex items-center justify-center text-slate-600">
          <User className="h-4 w-4" />
        </div>
      </div>

      {/* Main Scroll Body */}
      <div className="flex-1 p-4 space-y-4 overflow-y-auto">
        {trip ? (
          <>
            <div className="rounded-2xl border border-slate-200 bg-slate-50/70 p-4 space-y-2">
              <p className="text-sm font-semibold text-slate-800">
                Route: <span className="text-slate-900">{trip.origin} → {trip.destination}</span>
              </p>
              <div className="flex items-center justify-between text-xs">
                <span className="text-slate-600">Vehicle ID: #{trip.vehicleId}</span>
                <span className="inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full bg-emerald-100 text-emerald-700 font-semibold">
                  <MapPin className="h-3 w-3" /> GPS Locked
                </span>
              </div>
            </div>

            {/* 3 Primary Driver Action Buttons */}
            <label className="w-full flex items-center gap-4 p-4 rounded-2xl border-2 border-slate-200 bg-blue-50/40 hover:bg-blue-50 cursor-pointer transition">
              <div className="h-11 w-11 rounded-xl bg-blue-600 text-white flex items-center justify-center shrink-0">
                <Camera className="h-5 w-5" />
              </div>
              <span className="font-bold text-slate-900 text-base">Scan Bill / Odometer</span>
              <input
                type="file"
                accept="image/*"
                className="hidden"
                onChange={(e) => handleScanBill(e.target.files?.[0])}
              />
            </label>

            <button
              onClick={() => setManualOpen(true)}
              className="w-full flex items-center gap-4 p-4 rounded-2xl border-2 border-slate-200 bg-blue-50/40 hover:bg-blue-50 transition"
            >
              <div className="h-11 w-11 rounded-xl bg-blue-100 text-blue-700 flex items-center justify-center shrink-0">
                <IndianRupee className="h-5 w-5" />
              </div>
              <span className="font-bold text-slate-900 text-base">Add Manual Cash</span>
            </button>

            <button
              onClick={() => setCompleteOpen(true)}
              className="w-full flex items-center gap-4 p-4 rounded-2xl border-2 border-slate-200 bg-blue-50/40 hover:bg-blue-50 transition"
            >
              <div className="h-11 w-11 rounded-xl bg-indigo-100 text-indigo-700 flex items-center justify-center shrink-0">
                <Flag className="h-5 w-5" />
              </div>
              <span className="font-bold text-slate-900 text-base">End Trip</span>
            </button>

            {/* Voice Quick Input */}
            <div className="flex gap-2">
              <input
                className="input-field !py-2 text-xs"
                value={voiceText}
                onChange={(e) => setVoiceText(e.target.value)}
                placeholder="Say: diesel 4200 rupees"
              />
              <button onClick={handleVoiceParse} className="btn-secondary !px-3">
                <Mic className="h-4 w-4 text-blue-600" />
              </button>
            </div>

            {/* Expense Timeline */}
            <div className="pt-2">
              <div className="flex items-center justify-between mb-3">
                <h3 className="font-bold text-slate-900">Logged Expenses & Checkpoints</h3>
                <span className="text-xs font-bold text-blue-600">
                  Total: ₹{Number(totalExpense).toLocaleString('en-IN')}
                </span>
              </div>
              <div className="space-y-2.5">
                {expenses.length === 0 ? (
                  <p className="text-xs text-slate-400 text-center py-4">No expenses logged yet.</p>
                ) : (
                  expenses.map((e) => (
                    <div
                      key={e.id}
                      className="flex items-center justify-between p-3 rounded-xl bg-slate-50 border border-slate-100"
                    >
                      <div>
                        <p className="text-sm font-semibold text-slate-800">{e.category}</p>
                        <p className="text-[11px] text-slate-500">
                          {e.verificationStatus} · {e.notes || 'Entry'}
                        </p>
                      </div>
                      <p className="font-bold text-slate-900 text-sm">
                        ₹{Number(e.amount || 0).toLocaleString('en-IN')}
                      </p>
                    </div>
                  ))
                )}
              </div>
            </div>
          </>
        ) : (
          <div className="py-16 text-center space-y-2">
            <Truck className="h-12 w-12 text-slate-300 mx-auto" />
            <p className="font-bold text-slate-700">No active trip assigned</p>
            <p className="text-xs text-slate-500">
              Signed in as {profile?.name || 'Driver'}. Wait for owner dispatch.
            </p>
          </div>
        )}
      </div>

      {/* Bottom Mobile Navigation */}
      <div className="border-t border-slate-200 px-6 py-2.5 flex items-center justify-between bg-white">
        {[
          { id: 'home', label: 'Home', icon: Home },
          { id: 'trips', label: 'Trips', icon: Truck },
          { id: 'expenses', label: 'Expenses', icon: ReceiptText },
          { id: 'profile', label: 'Profile', icon: User },
        ].map((item) => {
          const Icon = item.icon;
          const active = activeTab === item.id;
          return (
            <button
              key={item.id}
              onClick={() => setActiveTab(item.id)}
              className={`flex flex-col items-center gap-0.5 text-[11px] font-semibold ${
                active ? 'text-blue-600' : 'text-slate-400'
              }`}
            >
              <Icon className="h-5 w-5" />
              <span>{item.label}</span>
            </button>
          );
        })}
      </div>

      {/* Manual Expense Modal */}
      {manualOpen && (
        <div className="fixed inset-0 z-50 bg-slate-900/50 flex items-center justify-center p-4">
          <form onSubmit={handleManualSubmit} className="card-surface w-full max-w-sm p-5 space-y-3">
            <h3 className="font-bold text-lg">Add Manual Cash Expense</h3>
            <select
              className="input-field"
              value={manualForm.category}
              onChange={(e) => setManualForm({ ...manualForm, category: e.target.value })}
            >
              <option value="DIESEL">DIESEL</option>
              <option value="TOLL">TOLL</option>
              <option value="DRIVER_FOOD">DRIVER_FOOD</option>
              <option value="REPAIR">REPAIR</option>
              <option value="GENERAL_EXPENSE">GENERAL_EXPENSE</option>
            </select>
            <input
              type="number"
              className="input-field"
              placeholder="Amount (₹)"
              value={manualForm.amount}
              onChange={(e) => setManualForm({ ...manualForm, amount: e.target.value })}
              required
            />
            <input
              className="input-field"
              placeholder="Notes"
              value={manualForm.notes}
              onChange={(e) => setManualForm({ ...manualForm, notes: e.target.value })}
            />
            <div className="flex gap-2 justify-end pt-2">
              <button type="button" onClick={() => setManualOpen(false)} className="btn-secondary">
                Cancel
              </button>
              <button type="submit" className="btn-primary">
                Save Expense
              </button>
            </div>
          </form>
        </div>
      )}

      {/* Complete Trip Modal */}
      {completeOpen && (
        <div className="fixed inset-0 z-50 bg-slate-900/50 flex items-center justify-center p-4">
          <form onSubmit={handleCompleteTrip} className="card-surface w-full max-w-sm p-5 space-y-3">
            <h3 className="font-bold text-lg">Complete Trip #{trip?.id}</h3>
            <input
              type="number"
              className="input-field"
              placeholder={`End Odometer (start: ${trip?.startOdometer || 0})`}
              value={endOdo}
              onChange={(e) => setEndOdo(e.target.value)}
              required
            />
            <div className="flex gap-2 justify-end pt-2">
              <button type="button" onClick={() => setCompleteOpen(false)} className="btn-secondary">
                Cancel
              </button>
              <button type="submit" className="btn-primary">
                End Trip
              </button>
            </div>
          </form>
        </div>
      )}
    </div>
  );
}
