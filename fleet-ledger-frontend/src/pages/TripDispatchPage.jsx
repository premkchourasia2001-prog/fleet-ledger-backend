import React, { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { Truck, CalendarPlus, Wallet, Upload, ArrowUpRight } from 'lucide-react';
import { ownerApi } from '../api/client';
import { useAuth } from '../context/AuthContext';

export default function TripDispatchPage() {
  const { showToast } = useAuth();
  const [vehicles, setVehicles] = useState([]);
  const [drivers, setDrivers] = useState([]);
  const [trips, setTrips] = useState([]);

  const [vForm, setVForm] = useState({
    registrationNumber: '',
    model: 'Tata Signa',
    expectedMileageKmpl: '4.5',
    tankCapacityLiters: '300',
    fastagBalance: '5000',
    preferredLanguage: 'HINDI',
  });

  const [tForm, setTForm] = useState({
    vehicleId: '',
    driverId: '',
    partyName: 'ABC Logistics',
    origin: 'Varanasi',
    destination: 'Kolkata',
    startOdometer: '48231',
    freightAmount: '58400',
    advanceGiven: '15000',
  });

  const [rechargeAmt, setRechargeAmt] = useState('2500');
  const [rechargeVehicleId, setRechargeVehicleId] = useState('');

  const load = async () => {
    try {
      const [vs, ds, dash] = await Promise.all([
        ownerApi.listVehicles(),
        ownerApi.listDrivers(),
        ownerApi.getDashboard(),
      ]);
      setVehicles(vs || []);
      setDrivers(ds || []);
      setTrips(dash?.liveTrips || []);
      if (vs?.length && !rechargeVehicleId) setRechargeVehicleId(String(vs[0].id));
      if (vs?.length && !tForm.vehicleId) setTForm((p) => ({ ...p, vehicleId: String(vs[0].id) }));
      if (ds?.length && !tForm.driverId) setTForm((p) => ({ ...p, driverId: String(ds[0].id) }));
    } catch (err) {
      showToast(err.message, 'error');
    }
  };

  useEffect(() => {
    load();
  }, []);

  const handleAddVehicle = async (e) => {
    e.preventDefault();
    try {
      await ownerApi.addVehicle({
        ...vForm,
        expectedMileageKmpl: Number(vForm.expectedMileageKmpl),
        tankCapacityLiters: Number(vForm.tankCapacityLiters),
        fastagBalance: Number(vForm.fastagBalance),
      });
      showToast('Vehicle registered successfully');
      setVForm((p) => ({ ...p, registrationNumber: '' }));
      load();
    } catch (err) {
      showToast(err.message, 'error');
    }
  };

  const handleRecharge = async () => {
    if (!rechargeVehicleId) return;
    try {
      await ownerApi.rechargeFastag(rechargeVehicleId, rechargeAmt);
      showToast(`Recharged FASTag by ₹${rechargeAmt}`);
      load();
    } catch (err) {
      showToast(err.message, 'error');
    }
  };

  const handleUploadPhoto = async (vehicleId, file) => {
    if (!file) return;
    try {
      await ownerApi.uploadVehiclePhoto(vehicleId, file);
      showToast('Vehicle photo uploaded');
      load();
    } catch (err) {
      showToast(err.message, 'error');
    }
  };

  const handleCreateTrip = async (e) => {
    e.preventDefault();
    try {
      const trip = await ownerApi.createTrip({
        vehicleId: Number(tForm.vehicleId),
        driverId: Number(tForm.driverId),
        partyName: tForm.partyName,
        origin: tForm.origin,
        destination: tForm.destination,
        startOdometer: Number(tForm.startOdometer),
        freightAmount: Number(tForm.freightAmount),
        advanceGiven: Number(tForm.advanceGiven),
      });
      showToast(`Trip #${trip.id} dispatched!`);
      load();
    } catch (err) {
      showToast(err.message, 'error');
    }
  };

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-extrabold text-slate-900">Trip Dispatch & Management</h1>
        <p className="text-sm text-slate-500">
          Register trucks, recharge FASTag wallets, and dispatch live trips
        </p>
      </div>

      <div className="grid grid-cols-1 xl:grid-cols-12 gap-5">
        {/* Register Vehicle */}
        <div className="xl:col-span-4 card-surface p-5 space-y-4">
          <h2 className="text-base font-bold flex items-center gap-2">
            <Truck className="h-5 w-5 text-blue-600" /> Register Vehicle
          </h2>
          <form onSubmit={handleAddVehicle} className="space-y-3">
            <div>
              <label className="text-xs font-semibold text-slate-600">Registration Number</label>
              <input
                className="input-field mt-1 uppercase"
                placeholder="UP65AB1234"
                value={vForm.registrationNumber}
                onChange={(e) => setVForm({ ...vForm, registrationNumber: e.target.value })}
                required
              />
            </div>
            <div className="grid grid-cols-2 gap-3">
              <div>
                <label className="text-xs font-semibold text-slate-600">Model</label>
                <input
                  className="input-field mt-1"
                  value={vForm.model}
                  onChange={(e) => setVForm({ ...vForm, model: e.target.value })}
                />
              </div>
              <div>
                <label className="text-xs font-semibold text-slate-600">Expected km/L</label>
                <input
                  type="number"
                  step="0.1"
                  className="input-field mt-1"
                  value={vForm.expectedMileageKmpl}
                  onChange={(e) => setVForm({ ...vForm, expectedMileageKmpl: e.target.value })}
                />
              </div>
            </div>
            <div className="grid grid-cols-2 gap-3">
              <div>
                <label className="text-xs font-semibold text-slate-600">Initial FASTag (₹)</label>
                <input
                  type="number"
                  className="input-field mt-1"
                  value={vForm.fastagBalance}
                  onChange={(e) => setVForm({ ...vForm, fastagBalance: e.target.value })}
                />
              </div>
              <div>
                <label className="text-xs font-semibold text-slate-600">Language</label>
                <select
                  className="input-field mt-1"
                  value={vForm.preferredLanguage}
                  onChange={(e) => setVForm({ ...vForm, preferredLanguage: e.target.value })}
                >
                  <option value="HINDI">HINDI</option>
                  <option value="ENGLISH">ENGLISH</option>
                  <option value="BENGALI">BENGALI</option>
                </select>
              </div>
            </div>
            <button type="submit" className="btn-primary w-full">
              Register Vehicle
            </button>
          </form>

          <div className="pt-4 border-t border-slate-100 space-y-2.5">
            <p className="text-xs font-bold text-slate-700 flex items-center gap-1.5">
              <Wallet className="h-4 w-4 text-emerald-600" /> Quick FASTag Recharge
            </p>
            <div className="flex gap-2">
              <select
                className="input-field !py-2 flex-1"
                value={rechargeVehicleId}
                onChange={(e) => setRechargeVehicleId(e.target.value)}
              >
                {vehicles.map((v) => (
                  <option key={v.id} value={v.id}>
                    {v.registrationNumber || v.vehicleNumber}
                  </option>
                ))}
              </select>
              <input
                type="number"
                className="input-field !py-2 w-24"
                value={rechargeAmt}
                onChange={(e) => setRechargeAmt(e.target.value)}
              />
            </div>
            <button onClick={handleRecharge} className="btn-secondary w-full">
              Recharge FASTag
            </button>
          </div>
        </div>

        {/* Assign New Trip */}
        <div className="xl:col-span-4 card-surface p-5 space-y-4">
          <h2 className="text-base font-bold flex items-center gap-2">
            <CalendarPlus className="h-5 w-5 text-blue-600" /> Assign New Trip
          </h2>
          <form onSubmit={handleCreateTrip} className="space-y-3">
            <div>
              <label className="text-xs font-semibold text-slate-600">Vehicle</label>
              <select
                className="input-field mt-1"
                value={tForm.vehicleId}
                onChange={(e) => setTForm({ ...tForm, vehicleId: e.target.value })}
                required
              >
                <option value="">Select Vehicle</option>
                {vehicles.map((v) => (
                  <option key={v.id} value={v.id}>
                    {v.registrationNumber || v.vehicleNumber} ({v.status})
                  </option>
                ))}
              </select>
            </div>
            <div>
              <label className="text-xs font-semibold text-slate-600">Driver</label>
              <select
                className="input-field mt-1"
                value={tForm.driverId}
                onChange={(e) => setTForm({ ...tForm, driverId: e.target.value })}
                required
              >
                <option value="">Select Driver</option>
                {drivers.map((d) => (
                  <option key={d.id} value={d.id}>
                    {d.name} ({d.email})
                  </option>
                ))}
              </select>
            </div>
            <div>
              <label className="text-xs font-semibold text-slate-600">Client Party Name</label>
              <input
                className="input-field mt-1"
                value={tForm.partyName}
                onChange={(e) => setTForm({ ...tForm, partyName: e.target.value })}
                required
              />
            </div>
            <div className="grid grid-cols-2 gap-3">
              <div>
                <label className="text-xs font-semibold text-slate-600">Origin</label>
                <input
                  className="input-field mt-1"
                  value={tForm.origin}
                  onChange={(e) => setTForm({ ...tForm, origin: e.target.value })}
                  required
                />
              </div>
              <div>
                <label className="text-xs font-semibold text-slate-600">Destination</label>
                <input
                  className="input-field mt-1"
                  value={tForm.destination}
                  onChange={(e) => setTForm({ ...tForm, destination: e.target.value })}
                  required
                />
              </div>
            </div>
            <div className="grid grid-cols-3 gap-2">
              <div>
                <label className="text-xs font-semibold text-slate-600">Start Odo</label>
                <input
                  type="number"
                  className="input-field mt-1"
                  value={tForm.startOdometer}
                  onChange={(e) => setTForm({ ...tForm, startOdometer: e.target.value })}
                  required
                />
              </div>
              <div>
                <label className="text-xs font-semibold text-slate-600">Freight (₹)</label>
                <input
                  type="number"
                  className="input-field mt-1"
                  value={tForm.freightAmount}
                  onChange={(e) => setTForm({ ...tForm, freightAmount: e.target.value })}
                  required
                />
              </div>
              <div>
                <label className="text-xs font-semibold text-slate-600">Advance (₹)</label>
                <input
                  type="number"
                  className="input-field mt-1"
                  value={tForm.advanceGiven}
                  onChange={(e) => setTForm({ ...tForm, advanceGiven: e.target.value })}
                  required
                />
              </div>
            </div>
            <button type="submit" className="btn-primary w-full">
              Assign Trip
            </button>
          </form>
        </div>

        {/* Trip Ledger & Vehicle Photos */}
        <div className="xl:col-span-4 card-surface p-5 space-y-4">
          <h2 className="text-base font-bold">Active Trip Ledger</h2>
          <div className="space-y-2.5 max-h-[380px] overflow-y-auto pr-1">
            {trips.length === 0 ? (
              <p className="text-sm text-slate-400">No active trips dispatched yet.</p>
            ) : (
              trips.map((t) => (
                <Link
                  key={t.id}
                  to={`/trips/${t.id}`}
                  className="block p-3.5 rounded-xl border border-slate-200 hover:border-blue-400 hover:bg-blue-50/40 transition"
                >
                  <div className="flex items-center justify-between mb-1">
                    <span className="text-xs font-bold text-slate-900">
                      Trip #{t.id} · {t.partyName || 'Client'}
                    </span>
                    <span className="text-[11px] font-bold px-2 py-0.5 rounded-full bg-emerald-100 text-emerald-700">
                      {t.status}
                    </span>
                  </div>
                  <p className="text-sm font-semibold text-slate-800">
                    {t.origin} → {t.destination}
                  </p>
                  <div className="flex items-center justify-between text-xs text-slate-500 mt-1.5">
                    <span>Freight: ₹{Number(t.freightAmount || 0).toLocaleString('en-IN')}</span>
                    <span className="text-blue-600 font-semibold inline-flex items-center gap-0.5">
                      Details <ArrowUpRight className="h-3.5 w-3.5" />
                    </span>
                  </div>
                </Link>
              ))
            )}
          </div>

          {vehicles.length > 0 && (
            <div className="pt-3 border-t border-slate-100">
              <p className="text-xs font-bold text-slate-600 mb-2">Upload Vehicle Photo</p>
              <label className="btn-secondary w-full cursor-pointer text-xs">
                <Upload className="h-4 w-4" />
                Select Photo for Vehicle #{rechargeVehicleId}
                <input
                  type="file"
                  accept="image/*"
                  className="hidden"
                  onChange={(e) => handleUploadPhoto(rechargeVehicleId, e.target.files?.[0])}
                />
              </label>
            </div>
          )}
        </div>
      </div>
    </div>
  );
}
