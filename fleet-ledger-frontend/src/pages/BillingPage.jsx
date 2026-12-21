import React, { useEffect, useState } from 'react';
import { CreditCard, CheckCircle2, Tag } from 'lucide-react';
import { ownerApi } from '../api/client';
import { useAuth } from '../context/AuthContext';

export default function BillingPage() {
  const { showToast } = useAuth();
  const [plans, setPlans] = useState([]);
  const [sub, setSub] = useState(null);
  const [couponCode, setCouponCode] = useState('PILOT20');
  const [billingCycle, setBillingCycle] = useState('MONTHLY');
  const [selectedPlanId, setSelectedPlanId] = useState(null);
  const [payable, setPayable] = useState(null);
  const [order, setOrder] = useState(null);

  useEffect(() => {
    Promise.all([ownerApi.getBillingPlans(), ownerApi.getSubscription()])
      .then(([p, s]) => {
        setPlans(p || []);
        setSub(s || null);
        if (p?.length) setSelectedPlanId(p[0].id);
      })
      .catch((err) => showToast(err.message, 'error'));
  }, []);

  const handleApplyCoupon = async (planId) => {
    try {
      const res = await ownerApi.applyCoupon({
        planId,
        billingCycle,
        couponCode,
      });
      setPayable(res.payableAmountInr);
      showToast(`Coupon applied! Payable: ₹${res.payableAmountInr}`);
    } catch (err) {
      showToast(err.message, 'error');
    }
  };

  const handleCheckout = async (planId) => {
    try {
      const res = await ownerApi.createCheckout({
        planId,
        billingCycle,
        couponCode,
      });
      setOrder(res);
      showToast(`Razorpay Order created: ${res.orderId}`);
    } catch (err) {
      showToast(err.message, 'error');
    }
  };

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-2xl font-extrabold text-slate-900">Billing & Razorpay Plans</h1>
          <p className="text-sm text-slate-500">
            Manage your Fleet Ledger subscription, coupons, and Razorpay checkout orders
          </p>
        </div>
        <div className="flex gap-2 items-center">
          <select
            className="input-field !py-2 w-36"
            value={billingCycle}
            onChange={(e) => setBillingCycle(e.target.value)}
          >
            <option value="MONTHLY">MONTHLY</option>
            <option value="ANNUAL">ANNUAL</option>
          </select>
          <input
            className="input-field !py-2 w-32 uppercase"
            placeholder="Coupon"
            value={couponCode}
            onChange={(e) => setCouponCode(e.target.value)}
          />
        </div>
      </div>

      {sub && (
        <div className="card-surface p-5 bg-gradient-to-r from-[#0b1628] to-blue-900 text-white flex flex-wrap items-center justify-between gap-4">
          <div className="flex items-center gap-3">
            <CreditCard className="h-8 w-8 text-blue-300" />
            <div>
              <p className="text-xs text-blue-200 uppercase font-semibold">Current Subscription</p>
              <p className="text-lg font-extrabold">{sub.status || 'NONE'}</p>
            </div>
          </div>
          {payable !== null && (
            <div className="bg-white/10 px-4 py-2 rounded-xl text-sm font-bold">
              Discounted Payable: ₹{payable}
            </div>
          )}
        </div>
      )}

      <div className="grid grid-cols-1 md:grid-cols-3 gap-5">
        {plans.map((p) => (
          <div
            key={p.id}
            className={`card-surface p-6 flex flex-col justify-between border-2 transition ${
              selectedPlanId === p.id ? 'border-blue-600' : 'border-transparent'
            }`}
          >
            <div>
              <h3 className="text-lg font-extrabold text-slate-900">{p.displayName}</h3>
              <p className="text-xs text-slate-500 mt-1">{p.description}</p>
              <p className="text-3xl font-extrabold text-slate-900 mt-4">
                ₹{billingCycle === 'ANNUAL' ? p.annualPriceInr : p.monthlyPriceInr}
                <span className="text-sm font-medium text-slate-400">
                  /{billingCycle === 'ANNUAL' ? 'yr' : 'mo'}
                </span>
              </p>
              <p className="mt-3 text-xs text-emerald-700 font-semibold flex items-center gap-1.5">
                <CheckCircle2 className="h-4 w-4" /> Up to {p.maxVehicles} vehicles
              </p>
            </div>
            <div className="mt-6 space-y-2">
              <button
                onClick={() => handleApplyCoupon(p.id)}
                className="btn-secondary w-full"
              >
                <Tag className="h-4 w-4" /> Apply Coupon
              </button>
              <button
                onClick={() => handleCheckout(p.id)}
                className="btn-primary w-full"
              >
                Checkout with Razorpay
              </button>
            </div>
          </div>
        ))}
      </div>

      {order && (
        <div className="card-surface p-5 bg-emerald-50 border-emerald-200 space-y-1 text-sm">
          <p className="font-bold text-emerald-900">Checkout Order Ready</p>
          <p className="font-mono text-xs text-emerald-800">
            Order ID: {order.orderId} · Amount: ₹{order.amountInr} · Status: {order.status}
          </p>
        </div>
      )}
    </div>
  );
}
