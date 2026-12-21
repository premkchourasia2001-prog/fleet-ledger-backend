import React, { useEffect, useState } from 'react';
import { useParams, Link } from 'react-router-dom';
import {
  MapPin,
  FileDown,
  ArrowLeft,
  AlertTriangle,
  IndianRupee,
  RefreshCw,
} from 'lucide-react';
import { ownerApi } from '../api/client';
import { useAuth } from '../context/AuthContext';

export default function TripDetailsPage() {
  const { tripId } = useParams();
  const { showToast } = useAuth();
  const [details, setDetails] = useState(null);
  const [location, setLocation] = useState(null);
  const [revenueOverride, setRevenueOverride] = useState('');
  const [loading, setLoading] = useState(true);

  const load = async () => {
    setLoading(true);
    try {
      const d = await ownerApi.getTripDetails(tripId);
      setDetails(d);
      if (d?.trip?.freightAmount && !revenueOverride) {
        setRevenueOverride(String(d.trip.freightAmount));
      }
      try {
        const loc = await ownerApi.getTripLocation(tripId);
        setLocation(loc);
      } catch {
        setLocation(null);
      }
    } catch (err) {
      showToast(err.message, 'error');
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    load();
  }, [tripId]);

  const handleDownloadPdf = async () => {
    try {
      await ownerApi.downloadTripPdf(tripId, revenueOverride);
      showToast(`Downloaded trip-${tripId}-summary.pdf`);
    } catch (err) {
      showToast(err.message, 'error');
    }
  };

  const handleReview = async (expenseId, decision) => {
    try {
      await ownerApi.reviewExpense(expenseId, {
        decision,
        adjustedAmount: null,
        reason: `Trip #${tripId} review`,
      });
      showToast(`Expense #${expenseId} updated to ${decision}`);
      load();
    } catch (err) {
      showToast(err.message, 'error');
    }
  };

  const trip = details?.trip;
  const expenses = details?.expenses || [];
  const totalExpense = Number(details?.totalExpense || 0);
  const freight = Number(trip?.freightAmount || 0);
  const advance = Number(trip?.advanceGiven || 0);
  const netProfit = freight - totalExpense;

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-3">
          <Link to="/dashboard" className="btn-secondary !p-2">
            <ArrowLeft className="h-4 w-4" />
          </Link>
          <div>
            <h1 className="text-2xl font-extrabold text-slate-900">
              Trip #{tripId} — {trip ? `${trip.origin} to ${trip.destination}` : 'Loading...'}
            </h1>
            <p className="text-sm text-emerald-600 font-semibold">
              Status: {trip?.status || '—'} · Party: {trip?.partyName || 'N/A'}
            </p>
          </div>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <input
            type="number"
            className="input-field !py-2 w-36"
            placeholder="Revenue (₹)"
            value={revenueOverride}
            onChange={(e) => setRevenueOverride(e.target.value)}
          />
          <button onClick={handleDownloadPdf} className="btn-primary">
            <FileDown className="h-4 w-4" />
            Export Summary PDF
          </button>
          <button onClick={load} className="btn-secondary !p-2.5">
            <RefreshCw className={`h-4 w-4 ${loading ? 'animate-spin' : ''}`} />
          </button>
        </div>
      </div>

      {/* Map + 4 Metric Cards matching reference */}
      <div className="grid grid-cols-1 lg:grid-cols-12 gap-5">
        <div className="lg:col-span-6 card-surface p-5 flex flex-col justify-between bg-gradient-to-br from-blue-50 via-white to-slate-50 min-h-[300px]">
          <div className="flex items-center justify-between">
            <span className="inline-flex items-center gap-1.5 text-xs font-bold text-blue-700 bg-blue-100 px-3 py-1 rounded-full">
              <MapPin className="h-3.5 w-3.5" /> Live Highway Route
            </span>
            <span className="text-xs text-slate-500">
              Odo: {trip?.startOdometer || '—'} → {trip?.endOdometer || 'LIVE'}
            </span>
          </div>

          <div className="my-6 flex items-center justify-between px-4">
            <div className="text-center">
              <div className="h-4 w-4 rounded-full bg-blue-600 mx-auto ring-4 ring-blue-100" />
              <p className="font-bold text-slate-900 mt-2">{trip?.origin || 'Origin'}</p>
            </div>
            <div className="flex-1 h-1 bg-gradient-to-r from-blue-600 via-emerald-500 to-indigo-600 mx-4 rounded-full relative" />
            <div className="text-center">
              <div className="h-4 w-4 rounded-full bg-indigo-600 mx-auto ring-4 ring-indigo-100" />
              <p className="font-bold text-slate-900 mt-2">{trip?.destination || 'Destination'}</p>
            </div>
          </div>

          <div className="bg-white rounded-xl border border-slate-200 p-4 flex flex-wrap items-center justify-between gap-2">
            <div>
              <p className="text-xs text-slate-500 font-semibold">Latest GPS Coordinates</p>
              <p className="text-sm font-bold text-slate-900 font-mono">
                {location?.latitude && location?.longitude
                  ? `${location.latitude.toFixed(4)}° N, ${location.longitude.toFixed(4)}° E`
                  : trip?.lastLatitude
                  ? `${trip.lastLatitude}° N, ${trip.lastLongitude}° E`
                  : 'Waiting for driver GPS ping...'}
              </p>
            </div>
            {trip?.fuelTheftAlert && (
              <span className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-red-600 text-white text-xs font-bold">
                <AlertTriangle className="h-3.5 w-3.5" /> FUEL THEFT ALERT
              </span>
            )}
          </div>
        </div>

        <div className="lg:col-span-6 grid grid-cols-2 gap-4">
          <div className="card-surface p-5 bg-emerald-50/70 border-emerald-200">
            <p className="text-xs font-semibold text-emerald-800">1. Freight Amount</p>
            <p className="text-2xl font-extrabold text-emerald-700 mt-2">
              ₹{freight.toLocaleString('en-IN')}
            </p>
            <p className="text-xs text-emerald-700 mt-1">
              {freight > 0 ? `${((netProfit / freight) * 100).toFixed(1)}% margin` : '—'}
            </p>
          </div>
          <div className="card-surface p-5 bg-amber-50/70 border-amber-200">
            <p className="text-xs font-semibold text-amber-800">2. Total Trip Expenses</p>
            <p className="text-2xl font-extrabold text-amber-700 mt-2">
              ₹{totalExpense.toLocaleString('en-IN')}
            </p>
            <p className="text-xs text-amber-700 mt-1">{expenses.length} entries logged</p>
          </div>
          <div className="card-surface p-5 bg-blue-50/70 border-blue-200">
            <p className="text-xs font-semibold text-blue-800">3. Advance Given</p>
            <p className="text-2xl font-extrabold text-blue-700 mt-2">
              ₹{advance.toLocaleString('en-IN')}
            </p>
          </div>
          <div className="card-surface p-5 bg-slate-50 border-slate-200">
            <p className="text-xs font-semibold text-slate-700">4. Net Profit / Loss</p>
            <p
              className={`text-2xl font-extrabold mt-2 ${
                netProfit >= 0 ? 'text-emerald-700' : 'text-red-600'
              }`}
            >
              {netProfit >= 0 ? '' : '-'}₹{Math.abs(netProfit).toLocaleString('en-IN')}
            </p>
            <p className="text-xs text-slate-500 mt-1">
              Pending review: {details?.pendingReviewCount || 0}
            </p>
          </div>
        </div>
      </div>

      {/* Expense Timeline */}
      <div className="card-surface p-5">
        <h2 className="text-lg font-bold text-slate-900 mb-4 flex items-center gap-2">
          <IndianRupee className="h-5 w-5 text-blue-600" /> Expense & Odometer Timeline
        </h2>
        <div className="overflow-x-auto">
          <table className="w-full text-sm text-left">
            <thead className="bg-slate-50 text-xs uppercase text-slate-600">
              <tr>
                <th className="px-4 py-3">Date</th>
                <th className="px-4 py-3">Category</th>
                <th className="px-4 py-3">Mode</th>
                <th className="px-4 py-3">Amount</th>
                <th className="px-4 py-3">Odometer</th>
                <th className="px-4 py-3">Status</th>
                <th className="px-4 py-3 text-right">Review</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {expenses.length === 0 ? (
                <tr>
                  <td colSpan={7} className="px-4 py-8 text-center text-slate-400">
                    No expenses logged for this trip yet.
                  </td>
                </tr>
              ) : (
                expenses.map((e) => (
                  <tr key={e.id} className="hover:bg-slate-50">
                    <td className="px-4 py-3">{e.expenseDate || 'Today'}</td>
                    <td className="px-4 py-3 font-semibold">{e.category}</td>
                    <td className="px-4 py-3 text-slate-500">{e.paymentMode}</td>
                    <td className="px-4 py-3 font-bold">
                      ₹{Number(e.amount || 0).toLocaleString('en-IN')}
                    </td>
                    <td className="px-4 py-3">{e.odometerReading || '—'}</td>
                    <td className="px-4 py-3">
                      <span
                        className={`px-2 py-0.5 rounded-full text-xs font-semibold ${
                          e.verificationStatus === 'APPROVED'
                            ? 'bg-emerald-100 text-emerald-700'
                            : e.verificationStatus === 'REJECTED'
                            ? 'bg-red-100 text-red-700'
                            : 'bg-amber-100 text-amber-800'
                        }`}
                      >
                        {e.verificationStatus}
                      </span>
                    </td>
                    <td className="px-4 py-3 text-right space-x-1.5 whitespace-nowrap">
                      {e.verificationStatus === 'PENDING_OWNER_APPROVAL' && (
                        <>
                          <button
                            onClick={() => handleReview(e.id, 'APPROVE')}
                            className="px-2 py-1 rounded-lg bg-emerald-600 text-white text-xs font-semibold"
                          >
                            Approve
                          </button>
                          <button
                            onClick={() => handleReview(e.id, 'REJECT')}
                            className="px-2 py-1 rounded-lg bg-red-600 text-white text-xs font-semibold"
                          >
                            Reject
                          </button>
                        </>
                      )}
                    </td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
}
