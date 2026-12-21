import React, { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  Truck,
  Activity,
  IndianRupee,
  AlertTriangle,
  Search,
  Fuel,
  ArrowUpRight,
  RefreshCw,
} from 'lucide-react';
import { ownerApi } from '../api/client';
import { useAuth } from '../context/AuthContext';

export default function OwnerDashboard() {
  const { showToast } = useAuth();
  const [data, setData] = useState({
    vehicles: [],
    liveTrips: [],
    flaggedExpensesCount: 0,
    pendingReviewCount: 0,
  });
  const [pendingExpenses, setPendingExpenses] = useState([]);
  const [search, setSearch] = useState('');
  const [statusFilter, setStatusFilter] = useState('ALL');
  const [loading, setLoading] = useState(true);

  const load = async () => {
    setLoading(true);
    try {
      const [dash, pending] = await Promise.all([
        ownerApi.getDashboard(),
        ownerApi.listPendingReview(),
      ]);
      setData(dash || {});
      setPendingExpenses(Array.isArray(pending) ? pending : []);
    } catch (err) {
      showToast(err.message, 'error');
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    load();
  }, []);

  const handleReview = async (expenseId, decision) => {
    try {
      await ownerApi.reviewExpense(expenseId, {
        decision,
        adjustedAmount: null,
        reason: `Reviewed from dashboard (${decision})`,
      });
      showToast(`Expense #${expenseId} marked ${decision}`);
      load();
    } catch (err) {
      showToast(err.message, 'error');
    }
  };

  const vehicles = data.vehicles || [];
  const filteredVehicles = vehicles.filter((v) => {
    const reg = (v.registrationNumber || v.vehicleNumber || '').toLowerCase();
    const matchesSearch = reg.includes(search.toLowerCase());
    const matchesStatus = statusFilter === 'ALL' || v.status === statusFilter;
    return matchesSearch && matchesStatus;
  });

  const liveTrips = data.liveTrips || [];
  const totalFreight = liveTrips.reduce((s, t) => s + Number(t.freightAmount || 0), 0);
  const totalAdvance = liveTrips.reduce((s, t) => s + Number(t.advanceGiven || 0), 0);

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-extrabold text-slate-900">Fleet Live Dashboard</h1>
          <p className="text-sm text-slate-500">
            Real-time vehicles, active dispatches, and pending expense approvals
          </p>
        </div>
        <button onClick={load} className="btn-secondary">
          <RefreshCw className={`h-4 w-4 ${loading ? 'animate-spin' : ''}`} />
          Refresh
        </button>
      </div>

      {/* KPI Row matching dashboard mockup */}
      <div className="grid grid-cols-2 lg:grid-cols-6 gap-4">
        <KpiCard label="Total Vehicles" value={vehicles.length} icon={Truck} color="blue" />
        <KpiCard label="Live Trips" value={liveTrips.length} icon={Activity} color="emerald" />
        <KpiCard
          label="Active Freight"
          value={`₹${totalFreight.toLocaleString('en-IN')}`}
          icon={IndianRupee}
          color="indigo"
        />
        <KpiCard
          label="Advance Given"
          value={`₹${totalAdvance.toLocaleString('en-IN')}`}
          icon={IndianRupee}
          color="amber"
        />
        <KpiCard
          label="Flagged Expenses"
          value={data.flaggedExpensesCount || 0}
          icon={AlertTriangle}
          color="red"
        />
        <KpiCard
          label="Pending Review"
          value={data.pendingReviewCount || 0}
          icon={AlertTriangle}
          color="orange"
        />
      </div>

      {/* Fleet Live Cards */}
      <div className="card-surface p-5">
        <div className="flex flex-wrap items-center justify-between gap-3 mb-5">
          <h2 className="text-lg font-bold text-slate-900">Fleet Live Vehicles</h2>
          <div className="flex flex-wrap gap-2">
            <div className="relative">
              <Search className="h-4 w-4 text-slate-400 absolute left-3 top-2.5" />
              <input
                className="input-field !py-2 pl-9 w-52"
                placeholder="Search plate..."
                value={search}
                onChange={(e) => setSearch(e.target.value)}
              />
            </div>
            <select
              className="input-field !py-2 w-40"
              value={statusFilter}
              onChange={(e) => setStatusFilter(e.target.value)}
            >
              <option value="ALL">Status: All</option>
              <option value="LIVE">LIVE</option>
              <option value="NOT_ASSIGNED">NOT_ASSIGNED</option>
            </select>
          </div>
        </div>

        {filteredVehicles.length === 0 ? (
          <div className="text-center py-12 text-slate-500 text-sm">
            No vehicles found. Register your first vehicle in{' '}
            <Link to="/dispatch" className="text-blue-600 font-semibold underline">
              Trips & Dispatch
            </Link>
            .
          </div>
        ) : (
          <div className="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-4 gap-4">
            {filteredVehicles.map((v) => {
              const trip = liveTrips.find((t) => t.vehicleId === v.id);
              const isLive = v.status === 'LIVE';
              return (
                <div
                  key={v.id}
                  className={`rounded-2xl border p-4 transition hover:shadow-md ${
                    isLive
                      ? 'border-emerald-200 bg-gradient-to-b from-emerald-50/40 to-white'
                      : 'border-slate-200 bg-white'
                  }`}
                >
                  <div className="flex items-start justify-between gap-2 mb-3">
                    <div className="flex items-center gap-2.5">
                      <div className="h-10 w-10 rounded-xl bg-[#0b1628] text-white flex items-center justify-center">
                        <Truck className="h-5 w-5" />
                      </div>
                      <div>
                        <p className="font-bold text-slate-900 text-sm">
                          {v.registrationNumber || v.vehicleNumber}
                        </p>
                        <p className="text-xs text-slate-500">{v.model || 'Heavy Truck'}</p>
                      </div>
                    </div>
                    <span
                      className={`px-2.5 py-0.5 rounded-full text-[11px] font-bold ${
                        isLive
                          ? 'bg-emerald-500 text-white'
                          : 'bg-slate-200 text-slate-700'
                      }`}
                    >
                      {v.status || 'IDLE'}
                    </span>
                  </div>

                  <div className="grid grid-cols-2 gap-2 text-xs py-2 border-y border-slate-100">
                    <div>
                      <p className="text-slate-400">FASTag Balance</p>
                      <p className="font-bold text-slate-800">
                        ₹{Number(v.fastagBalance || 0).toLocaleString('en-IN')}
                      </p>
                    </div>
                    <div>
                      <p className="text-slate-400 flex items-center gap-1">
                        <Fuel className="h-3 w-3" /> Mileage
                      </p>
                      <p className="font-bold text-slate-800">
                        {v.expectedMileageKmpl || 4.5} km/L
                      </p>
                    </div>
                  </div>

                  {trip ? (
                    <div className="mt-3 flex items-center justify-between text-xs">
                      <span className="font-medium text-slate-700 truncate">
                        {trip.origin} → {trip.destination}
                      </span>
                      <Link
                        to={`/trips/${trip.id}`}
                        className="inline-flex items-center gap-1 text-blue-600 font-semibold shrink-0 hover:underline"
                      >
                        Track <ArrowUpRight className="h-3.5 w-3.5" />
                      </Link>
                    </div>
                  ) : (
                    <p className="mt-3 text-xs text-slate-400">Ready for dispatch</p>
                  )}
                </div>
              );
            })}
          </div>
        )}
      </div>

      {/* Pending Owner Expense Reviews */}
      <div className="card-surface p-5">
        <div className="flex items-center justify-between mb-4">
          <h2 className="text-lg font-bold text-slate-900">
            Pending Expense Approvals ({pendingExpenses.length})
          </h2>
        </div>
        {pendingExpenses.length === 0 ? (
          <p className="text-sm text-slate-500 py-4">All driver expenses are reviewed.</p>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-sm text-left">
              <thead className="bg-slate-50 text-slate-600 text-xs uppercase">
                <tr>
                  <th className="px-4 py-3 rounded-l-lg">ID / Trip</th>
                  <th className="px-4 py-3">Category</th>
                  <th className="px-4 py-3">Claimed</th>
                  <th className="px-4 py-3">OCR Baseline</th>
                  <th className="px-4 py-3">Flags</th>
                  <th className="px-4 py-3 rounded-r-lg text-right">Actions</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {pendingExpenses.map((e) => (
                  <tr key={e.id} className="hover:bg-slate-50/70">
                    <td className="px-4 py-3 font-medium">
                      #{e.id} ·{' '}
                      <Link to={`/trips/${e.tripId}`} className="text-blue-600 hover:underline">
                        Trip #{e.tripId}
                      </Link>
                    </td>
                    <td className="px-4 py-3">{e.category}</td>
                    <td className="px-4 py-3 font-bold text-slate-900">
                      ₹{Number(e.amount || 0).toLocaleString('en-IN')}
                    </td>
                    <td className="px-4 py-3 text-slate-600">
                      {e.ocrAmountSnapshot ? `₹${e.ocrAmountSnapshot}` : 'Manual'}
                    </td>
                    <td className="px-4 py-3">
                      <span className="px-2 py-0.5 rounded-full text-xs bg-amber-100 text-amber-800 font-medium">
                        {e.fraudFlags || 'PENDING'}
                      </span>
                    </td>
                    <td className="px-4 py-3 text-right space-x-2 whitespace-nowrap">
                      <button
                        onClick={() => handleReview(e.id, 'APPROVE')}
                        className="px-2.5 py-1 rounded-lg bg-emerald-600 text-white text-xs font-semibold hover:bg-emerald-700"
                      >
                        Approve
                      </button>
                      {e.ocrAmountSnapshot && (
                        <button
                          onClick={() => handleReview(e.id, 'SNAP_TO_OCR')}
                          className="px-2.5 py-1 rounded-lg bg-blue-600 text-white text-xs font-semibold hover:bg-blue-700"
                        >
                          Snap OCR
                        </button>
                      )}
                      <button
                        onClick={() => handleReview(e.id, 'REJECT')}
                        className="px-2.5 py-1 rounded-lg bg-red-600 text-white text-xs font-semibold hover:bg-red-700"
                      >
                        Reject
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>
    </div>
  );
}

function KpiCard({ label, value, icon: Icon, color }) {
  const styles = {
    blue: 'bg-blue-50 text-blue-600',
    emerald: 'bg-emerald-50 text-emerald-600',
    indigo: 'bg-indigo-50 text-indigo-600',
    amber: 'bg-amber-50 text-amber-600',
    red: 'bg-red-50 text-red-600',
    orange: 'bg-orange-50 text-orange-600',
  };
  return (
    <div className="card-surface p-4 flex flex-col justify-between">
      <div className="flex items-center justify-between mb-2">
        <span className="text-xs font-medium text-slate-500">{label}</span>
        <div className={`h-8 w-8 rounded-lg flex items-center justify-center ${styles[color]}`}>
          <Icon className="h-4 w-4" />
        </div>
      </div>
      <p className="text-xl font-extrabold text-slate-900">{value}</p>
    </div>
  );
}
