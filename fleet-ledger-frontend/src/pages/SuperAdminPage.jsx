import React, { useEffect, useState } from 'react';
import { ShieldCheck, Plus } from 'lucide-react';
import { superAdminApi } from '../api/client';
import { useAuth } from '../context/AuthContext';

export default function SuperAdminPage() {
  const { showToast } = useAuth();
  const [owners, setOwners] = useState([]);
  const [plans, setPlans] = useState([]);
  const [coupons, setCoupons] = useState([]);
  const [otpSettings, setOtpSettings] = useState({ otpChannel: 'EMAIL', otpExpiryMinutes: 5 });

  const load = async () => {
    try {
      const [o, p, c, otp] = await Promise.all([
        superAdminApi.listOwners(),
        superAdminApi.listPlans(),
        superAdminApi.listCoupons(),
        superAdminApi.getOtpChannel(),
      ]);
      setOwners(o || []);
      setPlans(p || []);
      setCoupons(c || []);
      if (otp) setOtpSettings(otp);
    } catch (err) {
      showToast(err.message, 'error');
    }
  };

  useEffect(() => {
    load();
  }, []);

  const handleToggleCoupon = async (id) => {
    try {
      await superAdminApi.toggleCoupon(id);
      showToast('Coupon toggled');
      load();
    } catch (err) {
      showToast(err.message, 'error');
    }
  };

  const handleSaveOtp = async () => {
    try {
      await superAdminApi.updateOtpChannel(otpSettings);
      showToast('OTP settings updated');
    } catch (err) {
      showToast(err.message, 'error');
    }
  };

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-extrabold text-slate-900 flex items-center gap-2">
          <ShieldCheck className="h-6 w-6 text-blue-600" /> Super Admin Console
        </h1>
        <p className="text-sm text-slate-500">
          Manage all owners, subscription plans, discount coupons, and OTP settings
        </p>
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-3 gap-5">
        <div className="card-surface p-5">
          <p className="text-xs text-slate-500 font-semibold">Total Owners</p>
          <p className="text-3xl font-extrabold mt-1">{owners.length}</p>
        </div>
        <div className="card-surface p-5">
          <p className="text-xs text-slate-500 font-semibold">Subscription Plans</p>
          <p className="text-3xl font-extrabold mt-1">{plans.length}</p>
        </div>
        <div className="card-surface p-5">
          <p className="text-xs text-slate-500 font-semibold">Coupons</p>
          <p className="text-3xl font-extrabold mt-1">{coupons.length}</p>
        </div>
      </div>

      <div className="card-surface p-5 space-y-3">
        <h2 className="text-base font-bold">OTP Channel Settings</h2>
        <div className="flex flex-wrap gap-3 items-center">
          <select
            className="input-field !py-2 w-40"
            value={otpSettings.otpChannel || 'EMAIL'}
            onChange={(e) => setOtpSettings({ ...otpSettings, otpChannel: e.target.value })}
          >
            <option value="EMAIL">EMAIL</option>
            <option value="SMS">SMS</option>
          </select>
          <input
            type="number"
            className="input-field !py-2 w-32"
            value={otpSettings.otpExpiryMinutes || 5}
            onChange={(e) =>
              setOtpSettings({ ...otpSettings, otpExpiryMinutes: Number(e.target.value) })
            }
          />
          <button onClick={handleSaveOtp} className="btn-primary">
            Update OTP Settings
          </button>
        </div>
      </div>

      <div className="card-surface p-5">
        <h2 className="text-base font-bold mb-3">Coupons</h2>
        <div className="overflow-x-auto">
          <table className="w-full text-sm text-left">
            <thead className="bg-slate-50 text-xs uppercase text-slate-600">
              <tr>
                <th className="px-3 py-2">Code</th>
                <th className="px-3 py-2">Discount</th>
                <th className="px-3 py-2">Status</th>
                <th className="px-3 py-2 text-right">Action</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {coupons.map((c) => (
                <tr key={c.id}>
                  <td className="px-3 py-2 font-bold">{c.code}</td>
                  <td className="px-3 py-2">{c.discountPercent}%</td>
                  <td className="px-3 py-2">{c.active ? 'ACTIVE' : 'INACTIVE'}</td>
                  <td className="px-3 py-2 text-right">
                    <button
                      onClick={() => handleToggleCoupon(c.id)}
                      className="btn-secondary !py-1 !px-3 text-xs"
                    >
                      Toggle
                    </button>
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
