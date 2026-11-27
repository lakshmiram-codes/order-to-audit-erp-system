import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom';
import { AuthProvider } from './contexts/AuthContext';
import AppLayout from './layouts/AppLayout';
import ProtectedRoute from './routes/ProtectedRoute';
import LoginPage from './pages/LoginPage';
import AccessDeniedPage from './pages/AccessDeniedPage';
import DashboardPage from './features/dashboard/DashboardPage';
import SalesmanNewOrderPage from './features/orders/SalesmanNewOrderPage';
import OrdersPage from './features/orders/OrdersPage';
import OrderDetailsPage from './features/orders/OrderDetailsPage';
import InvoicesDispatchPage from './features/invoices/InvoicesDispatchPage';
import InvoiceDetailsPage from './features/invoices/InvoiceDetailsPage';
import DispatchesPage from './features/dispatches/DispatchesPage';
import DispatchDetailsPage from './features/dispatches/DispatchDetailsPage';
import PaymentsPage from './features/payments/PaymentsPage';
import InventoryPage from './features/inventory/InventoryPage';
import InventoryItemDetailsPage from './features/inventory/InventoryItemDetailsPage';
import PurchasesPage from './features/purchases/PurchasesPage';
import PurchaseDetailsPage from './features/purchases/PurchaseDetailsPage';
import BomPage from './features/bom/BomPage';
import BomFormPage from './features/bom/BomFormPage';
import BomDetailsPage from './features/bom/BomDetailsPage';
import ProductionRunsPage from './features/production/ProductionRunsPage';
import ProductionCreatePage from './features/production/ProductionCreatePage';
import ProductionDetailsPage from './features/production/ProductionDetailsPage';
import CostingPage from './features/costing/CostingPage';
import CustomersPage from './features/customers/CustomersPage';
import CustomerDetailsPage from './features/customers/CustomerDetailsPage';
import ProductsPage from './features/products/ProductsPage';
import ProductDetailsPage from './features/products/ProductDetailsPage';
import SuppliersPage from './features/suppliers/SuppliersPage';
import SupplierDetailsPage from './features/suppliers/SupplierDetailsPage';
import ReportsCenterPage from './features/reports/ReportsCenterPage';
import AuditLogsPage from './features/reports/AuditLogsPage';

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
            <Route path="access-denied" element={<AccessDeniedPage />} />
            <Route path="dashboard" element={<DashboardPage />} />

            <Route
              path="orders/new"
              element={
                <ProtectedRoute allowedRoles={['SALESMAN', 'ADMIN']}>
                  <SalesmanNewOrderPage />
                </ProtectedRoute>
              }
            />
            <Route
              path="orders"
              element={
                <ProtectedRoute allowedRoles={['SALESMAN', 'ADMIN', 'OWNER', 'ACCOUNTANT_AUDITOR']}>
                  <OrdersPage />
                </ProtectedRoute>
              }
            />
            <Route
              path="orders/:id"
              element={
                <ProtectedRoute allowedRoles={['SALESMAN', 'ADMIN', 'OWNER', 'ACCOUNTANT_AUDITOR']}>
                  <OrderDetailsPage />
                </ProtectedRoute>
              }
            />
            <Route
              path="invoices"
              element={
                <ProtectedRoute allowedRoles={['ADMIN', 'ACCOUNTANT_AUDITOR', 'OWNER', 'SALESMAN']}>
                  <InvoicesDispatchPage />
                </ProtectedRoute>
              }
            />
            <Route
              path="invoices/:id"
              element={
                <ProtectedRoute allowedRoles={['ADMIN', 'ACCOUNTANT_AUDITOR', 'OWNER', 'SALESMAN']}>
                  <InvoiceDetailsPage />
                </ProtectedRoute>
              }
            />
            <Route
              path="dispatches"
              element={
                <ProtectedRoute allowedRoles={['ADMIN', 'ACCOUNTANT_AUDITOR', 'OWNER', 'SALESMAN']}>
                  <DispatchesPage />
                </ProtectedRoute>
              }
            />
            <Route
              path="dispatches/:id"
              element={
                <ProtectedRoute allowedRoles={['ADMIN', 'ACCOUNTANT_AUDITOR', 'OWNER', 'SALESMAN']}>
                  <DispatchDetailsPage />
                </ProtectedRoute>
              }
            />
            <Route
              path="payments"
              element={
                <ProtectedRoute allowedRoles={['ADMIN', 'ACCOUNTANT_AUDITOR', 'OWNER']}>
                  <PaymentsPage />
                </ProtectedRoute>
              }
            />
            <Route
              path="inventory"
              element={
                <ProtectedRoute allowedRoles={['ADMIN', 'PRODUCTION_SUPERVISOR', 'ACCOUNTANT_AUDITOR', 'OWNER']}>
                  <InventoryPage />
                </ProtectedRoute>
              }
            />
            <Route
              path="inventory/:id"
              element={
                <ProtectedRoute allowedRoles={['ADMIN', 'PRODUCTION_SUPERVISOR', 'ACCOUNTANT_AUDITOR', 'OWNER']}>
                  <InventoryItemDetailsPage />
                </ProtectedRoute>
              }
            />
            <Route
              path="purchases"
              element={
                <ProtectedRoute allowedRoles={['ADMIN', 'PRODUCTION_SUPERVISOR', 'ACCOUNTANT_AUDITOR', 'OWNER']}>
                  <PurchasesPage />
                </ProtectedRoute>
              }
            />
            <Route
              path="purchases/:id"
              element={
                <ProtectedRoute allowedRoles={['ADMIN', 'PRODUCTION_SUPERVISOR', 'ACCOUNTANT_AUDITOR', 'OWNER']}>
                  <PurchaseDetailsPage />
                </ProtectedRoute>
              }
            />
            <Route
              path="bom"
              element={
                <ProtectedRoute allowedRoles={['ADMIN', 'PRODUCTION_SUPERVISOR', 'ACCOUNTANT_AUDITOR', 'OWNER']}>
                  <BomPage />
                </ProtectedRoute>
              }
            />
            <Route
              path="bom/new"
              element={
                <ProtectedRoute allowedRoles={['ADMIN', 'PRODUCTION_SUPERVISOR']}>
                  <BomFormPage />
                </ProtectedRoute>
              }
            />
            <Route
              path="bom/:id/edit"
              element={
                <ProtectedRoute allowedRoles={['ADMIN', 'PRODUCTION_SUPERVISOR']}>
                  <BomFormPage />
                </ProtectedRoute>
              }
            />
            <Route
              path="bom/:id"
              element={
                <ProtectedRoute allowedRoles={['ADMIN', 'PRODUCTION_SUPERVISOR', 'ACCOUNTANT_AUDITOR', 'OWNER']}>
                  <BomDetailsPage />
                </ProtectedRoute>
              }
            />
            <Route
              path="production"
              element={
                <ProtectedRoute allowedRoles={['PRODUCTION_SUPERVISOR', 'ADMIN', 'OWNER', 'ACCOUNTANT_AUDITOR']}>
                  <ProductionRunsPage />
                </ProtectedRoute>
              }
            />
            <Route
              path="production/new"
              element={
                <ProtectedRoute allowedRoles={['PRODUCTION_SUPERVISOR', 'ADMIN']}>
                  <ProductionCreatePage />
                </ProtectedRoute>
              }
            />
            <Route
              path="production/:id/edit"
              element={
                <ProtectedRoute allowedRoles={['PRODUCTION_SUPERVISOR', 'ADMIN']}>
                  <ProductionCreatePage />
                </ProtectedRoute>
              }
            />
            <Route
              path="production/:id"
              element={
                <ProtectedRoute allowedRoles={['PRODUCTION_SUPERVISOR', 'ADMIN', 'OWNER', 'ACCOUNTANT_AUDITOR']}>
                  <ProductionDetailsPage />
                </ProtectedRoute>
              }
            />
            <Route
              path="costing"
              element={
                <ProtectedRoute allowedRoles={['OWNER', 'PRODUCTION_SUPERVISOR', 'ADMIN', 'ACCOUNTANT_AUDITOR']}>
                  <CostingPage />
                </ProtectedRoute>
              }
            />
            <Route
              path="customers"
              element={
                <ProtectedRoute allowedRoles={['SALESMAN', 'ADMIN', 'OWNER', 'ACCOUNTANT_AUDITOR']}>
                  <CustomersPage />
                </ProtectedRoute>
              }
            />
            <Route
              path="customers/:id"
              element={
                <ProtectedRoute allowedRoles={['SALESMAN', 'ADMIN', 'OWNER', 'ACCOUNTANT_AUDITOR']}>
                  <CustomerDetailsPage />
                </ProtectedRoute>
              }
            />
            <Route
              path="products"
              element={
                <ProtectedRoute allowedRoles={['SALESMAN', 'ADMIN', 'PRODUCTION_SUPERVISOR', 'ACCOUNTANT_AUDITOR', 'OWNER']}>
                  <ProductsPage />
                </ProtectedRoute>
              }
            />
            <Route
              path="products/:id"
              element={
                <ProtectedRoute allowedRoles={['SALESMAN', 'ADMIN', 'PRODUCTION_SUPERVISOR', 'ACCOUNTANT_AUDITOR', 'OWNER']}>
                  <ProductDetailsPage />
                </ProtectedRoute>
              }
            />
            <Route
              path="suppliers"
              element={
                <ProtectedRoute allowedRoles={['ADMIN', 'PRODUCTION_SUPERVISOR', 'ACCOUNTANT_AUDITOR', 'OWNER']}>
                  <SuppliersPage />
                </ProtectedRoute>
              }
            />
            <Route
              path="suppliers/:id"
              element={
                <ProtectedRoute allowedRoles={['ADMIN', 'PRODUCTION_SUPERVISOR', 'ACCOUNTANT_AUDITOR', 'OWNER']}>
                  <SupplierDetailsPage />
                </ProtectedRoute>
              }
            />
            <Route
              path="reports"
              element={
                <ProtectedRoute allowedRoles={['ACCOUNTANT_AUDITOR', 'OWNER', 'ADMIN', 'PRODUCTION_SUPERVISOR']}>
                  <ReportsCenterPage />
                </ProtectedRoute>
              }
            />
            <Route
              path="audit-logs"
              element={
                <ProtectedRoute allowedRoles={['ACCOUNTANT_AUDITOR', 'ADMIN', 'OWNER']}>
                  <AuditLogsPage />
                </ProtectedRoute>
              }
            />
            <Route
              path="salesman/*"
              element={
                <ProtectedRoute allowedRoles={['SALESMAN']}>
                  <Navigate to="/orders/new" replace />
                </ProtectedRoute>
              }
            />
            <Route
              path="admin/*"
              element={
                <ProtectedRoute allowedRoles={['ADMIN']}>
                  <Navigate to="/dashboard" replace />
                </ProtectedRoute>
              }
            />
            <Route
              path="accountant/*"
              element={
                <ProtectedRoute allowedRoles={['ACCOUNTANT_AUDITOR']}>
                  <Navigate to="/reports" replace />
                </ProtectedRoute>
              }
            />
            <Route
              path="owner/*"
              element={
                <ProtectedRoute allowedRoles={['OWNER']}>
                  <Navigate to="/dashboard" replace />
                </ProtectedRoute>
              }
            />
          </Route>
          <Route path="*" element={<Navigate to="/dashboard" replace />} />
        </Routes>
      </BrowserRouter>
    </AuthProvider>
  );
}
