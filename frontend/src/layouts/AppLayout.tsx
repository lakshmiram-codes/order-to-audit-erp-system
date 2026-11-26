import React, { useState, useEffect } from 'react';
import { NavLink, Outlet, useNavigate } from 'react-router-dom';
import {
  LayoutDashboard,
  ShoppingCart,
  ClipboardList,
  Users,
  Package,
  Truck,
  FileText,
  CreditCard,
  Boxes,
  Factory,
  Layers,
  Calculator,
  BarChart3,
  ShieldCheck,
  LogOut,
  Menu,
  X,
  Wifi,
  WifiOff,
  ShoppingBag,
  ChevronLeft,
  ChevronRight,
} from 'lucide-react';
import { useAuth } from '../contexts/AuthContext';
import { RoleName } from '../types';

interface NavItem {
  to: string;
  label: string;
  icon: React.ReactNode;
  roles: RoleName[];
}

const NAV_ITEMS: NavItem[] = [
  { to: '/dashboard', label: 'Dashboard', icon: <LayoutDashboard className="w-4 h-4" />, roles: ['OWNER', 'ADMIN', 'PRODUCTION_SUPERVISOR', 'ACCOUNTANT_AUDITOR', 'SALESMAN'] },
  { to: '/orders/new', label: 'New Order (Mobile)', icon: <ShoppingCart className="w-4 h-4" />, roles: ['SALESMAN', 'ADMIN'] },
  { to: '/orders', label: 'Sales Orders', icon: <ClipboardList className="w-4 h-4" />, roles: ['SALESMAN', 'ADMIN', 'OWNER', 'ACCOUNTANT_AUDITOR'] },
  { to: '/invoices', label: 'GST Invoices & Dispatch', icon: <FileText className="w-4 h-4" />, roles: ['ADMIN', 'ACCOUNTANT_AUDITOR', 'OWNER', 'SALESMAN'] },
  { to: '/payments', label: 'Payments & Receivables', icon: <CreditCard className="w-4 h-4" />, roles: ['ADMIN', 'ACCOUNTANT_AUDITOR', 'OWNER'] },
  { to: '/inventory', label: 'Inventory & Ledger', icon: <Boxes className="w-4 h-4" />, roles: ['ADMIN', 'PRODUCTION_SUPERVISOR', 'ACCOUNTANT_AUDITOR', 'OWNER'] },
  { to: '/purchases', label: 'Purchases', icon: <ShoppingBag className="w-4 h-4" />, roles: ['ADMIN', 'PRODUCTION_SUPERVISOR', 'ACCOUNTANT_AUDITOR', 'OWNER'] },
  { to: '/bom', label: 'Bill of Materials', icon: <Layers className="w-4 h-4" />, roles: ['PRODUCTION_SUPERVISOR', 'ADMIN', 'OWNER'] },
  { to: '/production', label: 'Production Runs', icon: <Factory className="w-4 h-4" />, roles: ['PRODUCTION_SUPERVISOR', 'ADMIN', 'OWNER', 'ACCOUNTANT_AUDITOR'] },
  { to: '/costing', label: 'Cost per Packet', icon: <Calculator className="w-4 h-4" />, roles: ['OWNER', 'PRODUCTION_SUPERVISOR', 'ADMIN', 'ACCOUNTANT_AUDITOR'] },
  { to: '/customers', label: 'Customers', icon: <Users className="w-4 h-4" />, roles: ['ADMIN', 'SALESMAN', 'OWNER'] },
  { to: '/products', label: 'Products & Prices', icon: <Package className="w-4 h-4" />, roles: ['ADMIN', 'SALESMAN', 'OWNER'] },
  { to: '/suppliers', label: 'Suppliers', icon: <Truck className="w-4 h-4" />, roles: ['ADMIN', 'PRODUCTION_SUPERVISOR'] },
  { to: '/reports', label: 'Reports & Export', icon: <BarChart3 className="w-4 h-4" />, roles: ['ACCOUNTANT_AUDITOR', 'OWNER', 'ADMIN', 'PRODUCTION_SUPERVISOR'] },
  { to: '/audit-logs', label: 'Audit Trail', icon: <ShieldCheck className="w-4 h-4" />, roles: ['ACCOUNTANT_AUDITOR', 'ADMIN', 'OWNER'] },
];

export default function AppLayout() {
  const { user, logout, hasRole } = useAuth();
  const navigate = useNavigate();
  const [mobileOpen, setMobileOpen] = useState(false);
  const [collapsed, setCollapsed] = useState(false);
  const [online, setOnline] = useState(navigator.onLine);

  useEffect(() => {
    const onOnline = () => setOnline(true);
    const onOffline = () => setOnline(false);
    window.addEventListener('online', onOnline);
    window.addEventListener('offline', onOffline);
    return () => {
      window.removeEventListener('online', onOnline);
      window.removeEventListener('offline', onOffline);
    };
  }, []);

  const visibleNav = NAV_ITEMS.filter((item) => hasRole(...item.roles));

  const handleLogout = () => {
    logout();
    navigate('/login');
  };

  return (
    <div className="min-h-screen flex bg-slate-50">
      {/* Desktop Sidebar */}
      <aside
        className={`hidden md:flex flex-col bg-slate-900 text-slate-100 transition-all duration-200 ${
          collapsed ? 'w-16' : 'w-64'
        } shrink-0`}
      >
        <div className="h-14 flex items-center justify-between px-4 border-b border-slate-800">
          {!collapsed && (
            <div>
              <div className="text-sm font-bold tracking-tight text-white">Cauvery Snacks ERP</div>
              <div className="text-[11px] text-slate-400">Order-to-Audit System</div>
            </div>
          )}
          <button
            onClick={() => setCollapsed((c) => !c)}
            className="p-1.5 rounded-md hover:bg-slate-800 text-slate-400 hover:text-white"
            title={collapsed ? 'Expand sidebar' : 'Collapse sidebar'}
          >
            {collapsed ? <ChevronRight className="w-4 h-4" /> : <ChevronLeft className="w-4 h-4" />}
          </button>
        </div>

        <nav className="flex-1 overflow-y-auto py-3 px-2 space-y-1">
          {visibleNav.map((item) => (
            <NavLink
              key={item.to}
              to={item.to}
              className={({ isActive }) =>
                `flex items-center gap-3 px-3 py-2 rounded-lg text-sm font-medium transition-colors ${
                  isActive
                    ? 'bg-blue-600 text-white'
                    : 'text-slate-300 hover:bg-slate-800 hover:text-white'
                }`
              }
              title={item.label}
            >
              {item.icon}
              {!collapsed && <span className="truncate">{item.label}</span>}
            </NavLink>
          ))}
        </nav>

        <div className="p-3 border-t border-slate-800">
          {!collapsed && (
            <div className="mb-2 px-2">
              <div className="text-xs font-semibold text-white truncate">{user?.fullName}</div>
              <div className="text-[11px] text-blue-300">{user?.roles.join(', ')}</div>
            </div>
          )}
          <button
            onClick={handleLogout}
            className="w-full flex items-center justify-center gap-2 px-3 py-2 rounded-lg bg-slate-800 hover:bg-slate-700 text-slate-200 text-xs font-medium"
          >
            <LogOut className="w-4 h-4" />
            {!collapsed && <span>Sign Out</span>}
          </button>
        </div>
      </aside>

      {/* Mobile Drawer */}
      {mobileOpen && (
        <div className="fixed inset-0 z-50 md:hidden flex">
          <div className="fixed inset-0 bg-slate-900/60" onClick={() => setMobileOpen(false)} />
          <aside className="relative w-64 bg-slate-900 text-slate-100 flex flex-col h-full z-10">
            <div className="h-14 flex items-center justify-between px-4 border-b border-slate-800">
              <span className="font-bold text-sm">Cauvery Snacks ERP</span>
              <button onClick={() => setMobileOpen(false)} className="p-1 text-slate-300">
                <X className="w-5 h-5" />
              </button>
            </div>
            <nav className="flex-1 overflow-y-auto py-3 px-2 space-y-1">
              {visibleNav.map((item) => (
                <NavLink
                  key={item.to}
                  to={item.to}
                  onClick={() => setMobileOpen(false)}
                  className={({ isActive }) =>
                    `flex items-center gap-3 px-3 py-2.5 rounded-lg text-sm font-medium ${
                      isActive ? 'bg-blue-600 text-white' : 'text-slate-300 hover:bg-slate-800'
                    }`
                  }
                >
                  {item.icon}
                  <span>{item.label}</span>
                </NavLink>
              ))}
            </nav>
            <div className="p-3 border-t border-slate-800">
              <div className="text-xs font-semibold text-white mb-1">{user?.fullName}</div>
              <div className="text-[11px] text-blue-300 mb-2">{user?.roles.join(', ')}</div>
              <button
                onClick={handleLogout}
                className="w-full flex items-center justify-center gap-2 px-3 py-2 rounded-lg bg-slate-800 text-slate-200 text-xs font-medium"
              >
                <LogOut className="w-4 h-4" />
                <span>Sign Out</span>
              </button>
            </div>
          </aside>
        </div>
      )}

      {/* Main Content */}
      <div className="flex-1 flex flex-col min-w-0">
        <header className="h-14 bg-white border-b border-slate-200 flex items-center justify-between px-4 md:px-6 sticky top-0 z-20">
          <div className="flex items-center gap-3">
            <button
              onClick={() => setMobileOpen(true)}
              className="md:hidden p-1.5 rounded-md border border-slate-200 text-slate-600"
            >
              <Menu className="w-5 h-5" />
            </button>
            <div className="text-sm font-medium text-slate-600 hidden sm:block">
              Tamil Nadu (State 33) • GSTIN: <span className="font-mono text-slate-800">33AABCC1234F1Z5</span>
            </div>
          </div>

          <div className="flex items-center gap-3">
            <span
              className={`inline-flex items-center gap-1.5 px-2.5 py-1 rounded-full text-xs font-medium border ${
                online
                  ? 'bg-emerald-50 text-emerald-700 border-emerald-200'
                  : 'bg-amber-50 text-amber-800 border-amber-200'
              }`}
            >
              {online ? <Wifi className="w-3.5 h-3.5" /> : <WifiOff className="w-3.5 h-3.5" />}
              {online ? 'Online' : 'Offline Mode'}
            </span>
            <span className="text-xs font-medium px-2.5 py-1 rounded-md bg-slate-100 text-slate-700">
              {user?.username}
            </span>
          </div>
        </header>

        <main className="flex-1 p-4 md:p-6 max-w-7xl w-full mx-auto">
          <Outlet />
        </main>
      </div>
    </div>
  );
}
