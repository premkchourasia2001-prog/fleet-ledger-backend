import React, { useEffect, useState } from 'react';
import { Users, Mail, Phone } from 'lucide-react';
import { ownerApi } from '../api/client';
import { useAuth } from '../context/AuthContext';

export default function DriversPage() {
  const { showToast } = useAuth();
  const [drivers, setDrivers] = useState([]);

  useEffect(() => {
    ownerApi
      .listDrivers()
      .then((res) => setDrivers(res || []))
      .catch((err) => showToast(err.message, 'error'));
  }, []);

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-extrabold text-slate-900">Drivers</h1>
        <p className="text-sm text-slate-500">All drivers linked to your Fleet Ledger account</p>
      </div>

      <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-4">
        {drivers.length === 0 ? (
          <div className="card-surface p-8 text-center text-sm text-slate-500 col-span-full">
            No drivers found yet. Register a driver with your Owner ID from the Login/Register page.
          </div>
        ) : (
          drivers.map((d) => (
            <div key={d.id} className="card-surface p-5 flex items-start gap-4">
              <div className="h-12 w-12 rounded-2xl bg-blue-50 text-blue-600 flex items-center justify-center shrink-0">
                <Users className="h-6 w-6" />
              </div>
              <div className="min-w-0 space-y-1">
                <p className="font-bold text-slate-900 truncate">{d.name}</p>
                <p className="text-xs text-slate-500 flex items-center gap-1.5 truncate">
                  <Mail className="h-3.5 w-3.5" /> {d.email}
                </p>
                <p className="text-xs text-slate-500 flex items-center gap-1.5">
                  <Phone className="h-3.5 w-3.5" /> {d.phone || 'N/A'}
                </p>
                <span className="inline-block mt-1 px-2 py-0.5 rounded-full text-[11px] font-semibold bg-emerald-100 text-emerald-700">
                  Driver ID #{d.id}
                </span>
              </div>
            </div>
          ))
        )}
      </div>
    </div>
  );
}
