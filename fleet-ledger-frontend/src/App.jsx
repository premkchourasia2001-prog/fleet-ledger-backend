import React from 'react';
import { BrowserRouter, Routes, Route, Navigate } from 'react-router-dom';
import { AuthProvider, useAuth } from './context/AuthContext';
import AppLayout from './components/AppLayout';
import LoginPage from './pages/LoginPage';
import OwnerDashboard from './pages/OwnerDashboard';
import TripDispatchPage from './pages/TripDispatchPage';
import TripDetailsPage from './pages/TripDetailsPage';
import AntiTheftPage from './pages/AntiTheftPage';
import DriversPage from './pages/DriversPage';
import BillingPage from './pages/BillingPage';
import SuperAdminPage from './pages/SuperAdminPage';
import DriverMobilePage from './pages/DriverMobilePage';
import SettingsPage from './pages/SettingsPage';

function ProtectedRoute({ children }) {
  const { isAuthenticated } = useAuth();
  return isAuthenticated ? children : <Navigate to="/login" replace />;
}

export default function App() {
  return (
    <AuthProvider>
      <BrowserRouter>
        <Routes>
          <Route path="/login" element={<LoginPage />} />
          <Route
            path="/"
            element={
              <ProtectedRoute>
                <AppLayout />
              </ProtectedRoute>
            }
          >
            <Route index element={<Navigate to="/dashboard" replace />} />
            <Route path="dashboard" element={<OwnerDashboard />} />
            <Route path="dispatch" element={<TripDispatchPage />} />
            <Route path="trips/:tripId" element={<TripDetailsPage />} />
            <Route path="drivers" element={<DriversPage />} />
            <Route path="anti-theft" element={<AntiTheftPage />} />
            <Route path="billing" element={<BillingPage />} />
            <Route path="super-admin" element={<SuperAdminPage />} />
            <Route path="driver" element={<DriverMobilePage />} />
            <Route path="settings" element={<SettingsPage />} />
          </Route>
          <Route path="*" element={<Navigate to="/dashboard" replace />} />
        </Routes>
      </BrowserRouter>
    </AuthProvider>
  );
}
