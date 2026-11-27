export type RoleName =
  | 'SALESMAN'
  | 'ADMIN'
  | 'PRODUCTION_SUPERVISOR'
  | 'ACCOUNTANT_AUDITOR'
  | 'OWNER';

export interface AuthUser {
  userId: number;
  username: string;
  fullName: string;
  email: string;
  roles: RoleName[];
}

export interface ApiResponse<T> {
  success: boolean;
  message: string;
  data: T;
  timestamp: string;
}

export interface PageResponse<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  last: boolean;
}

export type ProductType = 'RAW_MATERIAL' | 'PACKAGING_MATERIAL' | 'FINISHED_GOOD';

export interface ProductPackSize {
  id: number;
  productId: number;
  packLabel: string;
  netWeightGrams: number;
  unitCode: string;
  packetsPerCarton: number;
  sellingPrice: number;
  availableStock: number;
  active: boolean;
}

export interface Product {
  id: number;
  sku: string;
  name: string;
  category: string;
  productType: ProductType;
  description?: string;
  hsnCode: string;
  gstRate: number;
  baseSellingPrice: number;
  unitCode: string;
  packWeightGrams?: number;
  packetsPerCarton: number;
  reorderLevel: number;
  availableStock: number;
  active: boolean;
  packSizes?: ProductPackSize[];
}

export interface ProductPrice {
  id: number;
  productId: number;
  packSizeId?: number;
  packLabel?: string;
  priceListName: string;
  unitPrice: number;
  effectiveFrom: string;
  effectiveTo?: string;
  active: boolean;
}

export interface UnitOfMeasure {
  code: string;
  name: string;
  category: string;
  baseUnitCode: string;
  conversionToBase: number;
}

export type CustomerType = 'RETAILER' | 'DISTRIBUTOR' | 'WHOLESALER' | 'OTHER';

export interface Customer {
  id: number;
  code: string;
  name: string;
  customerType: CustomerType;
  gstin?: string;
  pan?: string;
  contactPerson?: string;
  billingAddress?: string;
  shippingAddress?: string;
  city?: string;
  state: string;
  stateCode: string;
  pincode?: string;
  country?: string;
  phone?: string;
  email?: string;
  paymentTerms?: string;
  creditLimit: number;
  assignedSalesmanId?: number;
  assignedSalesmanName?: string;
  active: boolean;
}

export interface CustomerPrice {
  id: number;
  customerId: number;
  productId: number;
  productSku: string;
  productName: string;
  packSizeId?: number;
  packLabel?: string;
  customPrice: number;
  effectiveFrom: string;
  effectiveTo?: string;
  active: boolean;
}

export interface Supplier {
  id: number;
  code: string;
  name: string;
  gstin?: string;
  contactPerson?: string;
  state: string;
  stateCode: string;
  pincode?: string;
  phone?: string;
  email?: string;
  address?: string;
  paymentTerms?: string;
  supplierCategory?: string;
  active: boolean;
}

export type InventoryItemType = 'RAW_MATERIAL' | 'PACKAGING_MATERIAL' | 'WIP' | 'FINISHED_GOOD';

export type PurchaseStatus = 'DRAFT' | 'RECEIVED' | 'CANCELLED' | 'REVERSED';

export interface StockSummary {
  inventoryItemId: number;
  code: string;
  name: string;
  itemType: InventoryItemType;
  unitCode: string;
  quantityOnHand: number;
  avgUnitCost: number;
  totalValue: number;
  reorderLevel: number;
  lowStock: boolean;
  outOfStock: boolean;
  active: boolean;
  productId?: number;
  packSizeId?: number;
  packLabel?: string;
}

export interface StockLedgerEntry {
  id: number;
  inventoryItemId: number;
  itemCode: string;
  itemName: string;
  itemType: InventoryItemType;
  transactionType: string;
  quantityDelta: number;
  quantityIn: number;
  quantityOut: number;
  balanceAfter: number;
  unitCode: string;
  unitCost: number;
  totalCost: number;
  sourceDocType: string;
  sourceDocId: number;
  sourceDocNumber: string;
  transactionDate: string;
  createdAt?: string;
  createdByUsername: string;
  remarks?: string;
}

export interface InventoryItemDetails {
  item: StockSummary;
  recentMovements: StockLedgerEntry[];
}

export interface PurchaseItem {
  id: number;
  inventoryItemId: number;
  itemCode: string;
  itemName: string;
  itemType: InventoryItemType;
  quantity: number;
  unitCode: string;
  baseQuantity: number;
  baseUnitCode: string;
  unitRate: number;
  lineTotal: number;
  batchNumber?: string;
  expiryDate?: string;
  remarks?: string;
}

export interface Purchase {
  id: number;
  purchaseNumber: string;
  supplierId: number;
  supplierCode: string;
  supplierName: string;
  purchaseDate: string;
  supplierInvoiceNo?: string;
  supplierInvoiceDate?: string;
  subtotal: number;
  taxAmount: number;
  totalAmount: number;
  status: PurchaseStatus;
  receivedDate?: string;
  receivedAt?: string;
  createdByUsername?: string;
  receivedByUsername?: string;
  notes?: string;
  createdAt?: string;
  items: PurchaseItem[];
}

export type BomStatus = 'DRAFT' | 'ACTIVE' | 'INACTIVE' | 'SUPERSEDED';
export type PackagingRule = 'UNIT_PACK' | 'OUTER_CARTON' | 'BOM_PROPORTIONAL';

export interface BomItem {
  id: number;
  inventoryItemId: number;
  itemCode: string;
  itemName: string;
  itemRole: InventoryItemType;
  standardQty: number;
  unitCode: string;
  baseQty: number;
  baseUnitCode: string;
  packagingRule: PackagingRule;
  remarks?: string;
  createdAt?: string;
}

export interface Bom {
  id: number;
  bomCode: string;
  productId: number;
  productName: string;
  productSku: string;
  packSizeId?: number;
  packLabel?: string;
  versionNumber: number;
  batchSize: number;
  expectedOutputQty: number;
  outputUnitCode: string;
  status: BomStatus;
  effectiveDate: string;
  effectiveUntil?: string;
  active: boolean;
  description?: string;
  notes?: string;
  createdByUsername?: string;
  createdAt?: string;
  updatedByUsername?: string;
  updatedAt?: string;
  items: BomItem[];
}

export interface BomCalculationLine {
  inventoryItemId: number;
  itemCode: string;
  itemName: string;
  itemRole: InventoryItemType;
  standardQtyPerBom: number;
  scaledQty: number;
  unitCode: string;
  baseQtyPerBom: number;
  scaledBaseQty: number;
  baseUnitCode: string;
  packagingRule: PackagingRule;
  remarks?: string;
}

export interface BomCalculationResponse {
  bomId: number;
  bomCode: string;
  versionNumber: number;
  productId: number;
  productName: string;
  packSizeId?: number;
  packLabel?: string;
  bomExpectedOutputQty: number;
  requestedOutputQty: number;
  outputUnitCode: string;
  scaleFactor: number;
  readOnlyEstimate: boolean;
  components: BomCalculationLine[];
}

export interface BomVersionComparisonItem {
  inventoryItemId: number;
  itemCode: string;
  itemName: string;
  itemRole: InventoryItemType;
  changeType: 'ADDED' | 'REMOVED' | 'MODIFIED' | 'UNCHANGED';
  fromQty?: number;
  fromUnitCode?: string;
  toQty?: number;
  toUnitCode?: string;
  qtyDiff: number;
}

export interface BomVersionComparison {
  fromBomId: number;
  fromVersion: number;
  fromStatus: BomStatus;
  toBomId: number;
  toVersion: number;
  toStatus: BomStatus;
  bomCode: string;
  productName: string;
  packLabel?: string;
  fromExpectedOutputQty: number;
  toExpectedOutputQty: number;
  diffs: BomVersionComparisonItem[];
}

export type ProductionRunStatus =
  | 'CREATED'
  | 'DRAFT'
  | 'PLANNED'
  | 'IN_PROGRESS'
  | 'MATERIALS_ISSUED'
  | 'COMPLETED'
  | 'POSTED'
  | 'CANCELLED';

export type VarianceStatus = 'WITHIN_TOLERANCE' | 'ABOVE_TOLERANCE' | 'NOT_APPLICABLE';

export interface MaterialIssue {
  id: number;
  inventoryItemId: number;
  itemCode: string;
  itemName: string;
  itemRole: InventoryItemType;
  packagingRule?: PackagingRule;
  plannedQty: number;
  plannedBaseQty: number;
  baseUnitCode: string;
  issuedQty: number;
  actualConsumedQty: number;
  wastageQty: number;
  returnedQty: number;
  actualBaseQty: number;
  unitCode: string;
  availableStock: number;
  varianceQty: number;
  variancePct: number;
  varianceFlagged: boolean;
  unitCost: number;
  totalCost: number;
  confirmed: boolean;
  remarks?: string;
}

export interface ProductionOutputSnapshot {
  id: number;
  productId: number;
  packSizeId?: number;
  unitCode: string;
  goodOutputQty: number;
  rejectedOutputQty: number;
  recordedAt: string;
  recordedByUsername: string;
  remarks?: string;
}

export interface MaterialAvailability {
  inventoryItemId: number;
  itemCode: string;
  itemName: string;
  itemRole: InventoryItemType;
  requiredQty: number;
  unitCode: string;
  requiredBaseQty: number;
  baseUnitCode: string;
  availableBaseQty: number;
  shortageBaseQty: number;
  availableQty: number;
  shortageQty: number;
  sufficient: boolean;
}

export interface ProductionAvailability {
  productionRunId: number;
  runNumber: string;
  plannedOutputQty: number;
  outputUnitCode: string;
  allSufficient: boolean;
  materials: MaterialAvailability[];
}

export interface MaterialVariance {
  inventoryItemId: number;
  itemCode: string;
  itemName: string;
  itemRole: InventoryItemType;
  plannedQty: number;
  issuedQty: number;
  actualConsumedQty: number;
  damagedQty: number;
  returnedQty: number;
  unitCode: string;
  varianceQty: number;
  variancePct: number;
  varianceStatus: VarianceStatus;
  remarks?: string;
}

export interface ProductionVariance {
  productionRunId: number;
  runNumber: string;
  productName: string;
  packLabel?: string;
  status: ProductionRunStatus;
  tolerancePct: number;
  expectedOutputQty: number;
  actualGoodOutput?: number;
  rejectedOutputQty: number;
  outputUnitCode: string;
  outputShortfallQty: number;
  yieldVariancePct?: number;
  yieldStatus: VarianceStatus;
  yieldAlert: boolean;
  consumptionAlert: boolean;
  materials: MaterialVariance[];
}

export interface ProductionExpense {
  id: number;
  expenseType: 'LABOUR' | 'GAS_POWER' | 'OTHER';
  description: string;
  amount: number;
  recordedAt: string;
}

export interface CostingRecord {
  id: number;
  productionRunId: number;
  runNumber: string;
  productName: string;
  productionDate: string;
  status: 'PROVISIONAL' | 'FINALIZED';
  rawMaterialCost: number;
  packagingCost: number;
  labourCost: number;
  gasPowerCost: number;
  otherOverheadCost: number;
  plannedProductionCost: number;
  totalProductionCost: number;
  costVarianceAmount: number;
  costVariancePct: number;
  goodOutputQty: number;
  costPerPacket: number;
  sellingPricePerPacket: number;
  estimatedMarginPerPacket: number;
  estimatedMarginPct: number;
  valuationMethod: string;
  allocationRule: string;
  calculatedAt?: string;
  finalizedAt?: string;
  finalizedByUsername?: string;
}

export interface ProductionRun {
  id: number;
  runNumber: string;
  productId: number;
  productName: string;
  packSizeId?: number;
  packLabel?: string;
  bomId: number;
  bomCode: string;
  bomVersion: number;
  batchSize: number;
  productionDate: string;
  plannedStartAt?: string;
  startedAt?: string;
  completedAt?: string;
  expectedOutputQty: number;
  expectedOutputUnitCode: string;
  actualGoodOutput?: number;
  damagedOutputQty: number;
  rawMaterialWastageQty: number;
  damagedPackagingQty: number;
  cartonsUsed: number;
  yieldVariancePct?: number;
  yieldAlert: boolean;
  consumptionAlert: boolean;
  actualsRecorded: boolean;
  status: ProductionRunStatus;
  supervisorId: number;
  supervisorName: string;
  postedAt?: string;
  createdAt?: string;
  updatedAt?: string;
  notes?: string;
  materialIssues: MaterialIssue[];
  outputs?: ProductionOutputSnapshot[];
  expenses: ProductionExpense[];
  costing?: CostingRecord;
}

export interface StockCheck {
  productId: number;
  packSizeId?: number;
  productName: string;
  requestedQty: number;
  availableQty: number;
  shortageQty: number;
  sufficient: boolean;
}

export interface OrderAvailability {
  orderId: number;
  orderNumber: string;
  status: SalesOrderStatus;
  allSufficient: boolean;
  items: StockCheck[];
}

export type SalesOrderStatus =
  | 'DRAFT'
  | 'SUBMITTED'
  | 'APPROVED'
  | 'REJECTED'
  | 'INVOICED'
  | 'PARTIALLY_DISPATCHED'
  | 'DISPATCHED'
  | 'CANCELLED';

export interface SalesOrderItem {
  id: number;
  productId: number;
  packSizeId?: number;
  packLabel?: string;
  productSku: string;
  productName: string;
  hsnCode: string;
  gstRate: number;
  quantity: number;
  dispatchedQuantity?: number;
  remainingQuantity?: number;
  unitCode: string;
  unitPrice: number;
  discountAmount?: number;
  lineSubtotal: number;
}

export interface SalesOrder {
  id: number;
  orderNumber: string;
  customerId: number;
  customerName: string;
  customerState: string;
  customerStateCode: string;
  customerGstin?: string;
  salesmanId: number;
  salesmanName: string;
  orderDate: string;
  requestedDeliveryDate?: string;
  status: SalesOrderStatus;
  subtotal: number;
  estimatedTax: number;
  estimatedTotal: number;
  applicableGstType: string;
  stockSufficient: boolean;
  stockChecks: StockCheck[];
  rejectionReason?: string;
  notes?: string;
  approvedByName?: string;
  approvedAt?: string;
  submittedAt?: string;
  rejectedAt?: string;
  createdAt?: string;
  updatedAt?: string;
  items: SalesOrderItem[];
}

export interface InvoiceItem {
  id: number;
  salesOrderItemId?: number;
  productId: number;
  packSizeId?: number;
  packLabel?: string;
  hsnCode: string;
  description: string;
  quantity: number;
  unitCode: string;
  unitPrice: number;
  taxableValue: number;
  gstRate: number;
  cgstAmount: number;
  sgstAmount: number;
  igstAmount: number;
  lineTotal: number;
}

export interface DispatchItemInfo {
  id: number;
  salesOrderItemId: number;
  invoiceItemId?: number;
  productId: number;
  productSku: string;
  productName: string;
  packSizeId?: number;
  packLabel?: string;
  quantity: number;
  unitCode: string;
  orderedQuantity: number;
  remainingQuantity: number;
  stockLedgerId?: number;
}

export interface DispatchInfo {
  id: number;
  dispatchNumber: string;
  status: 'DRAFT' | 'CONFIRMED';
  salesOrderId: number;
  orderNumber: string;
  invoiceId: number;
  invoiceNumber: string;
  customerId: number;
  customerName: string;
  dispatchDate: string;
  vehicleNumber?: string;
  transporterName?: string;
  remarks?: string;
  dispatchedByName?: string;
  confirmedByName?: string;
  confirmedAt?: string;
  createdAt?: string;
  items: DispatchItemInfo[];
}

export interface CreditNoteInfo {
  id: number;
  creditNoteNumber: string;
  invoiceId: number;
  invoiceNumber?: string;
  customerName?: string;
  interState?: boolean;
  creditDate: string;
  taxableAmount?: number;
  cgstAmount?: number;
  sgstAmount?: number;
  igstAmount?: number;
  amount: number;
  reason: string;
  createdByUsername?: string;
  createdAt?: string;
}

export interface Invoice {
  id: number;
  invoiceNumber: string;
  financialYear: string;
  invoiceDate: string;
  dueDate?: string;
  salesOrderId: number;
  orderNumber: string;
  customerId: number;
  customerName: string;
  customerBillingAddress?: string;
  customerGstin?: string;
  sellerName?: string;
  sellerAddress?: string;
  sellerGstin: string;
  sellerState: string;
  placeOfSupply: string;
  interState: boolean;
  taxableTotal: number;
  cgstTotal: number;
  sgstTotal: number;
  igstTotal: number;
  grandTotal: number;
  allocatedAmount: number;
  creditNoteAmount: number;
  outstandingAmount: number;
  termsAndConditions?: string;
  status: 'POSTED' | 'PARTIALLY_PAID' | 'PAID' | 'CANCELLED';
  fulfilmentStatus?: 'PENDING_DISPATCH' | 'PARTIALLY_DISPATCHED' | 'DISPATCHED' | 'CANCELLED';
  dispatched: boolean;
  dispatch?: DispatchInfo;
  dispatches?: DispatchInfo[];
  items: InvoiceItem[];
}

export interface Payment {
  id: number;
  paymentNumber: string;
  customerId: number;
  customerName: string;
  paymentDate: string;
  amount: number;
  unallocatedAmount?: number;
  paymentMode: string;
  referenceNumber?: string;
  notes?: string;
  status: 'RECORDED' | 'REVERSED';
  reversalReason?: string;
  reversedAt?: string;
  reversedByUsername?: string;
  recordedByUsername?: string;
  allocations: {
    invoiceId: number;
    invoiceNumber: string;
    allocatedAmount: number;
    reversed?: boolean;
    reversedAt?: string;
  }[];
}

export interface CustomerReceivable {
  customerId: number;
  customerName: string;
  customerType: string;
  totalInvoiced: number;
  totalPaid: number;
  totalReceipts: number;
  unallocatedAdvance: number;
  totalCreditNotes: number;
  outstandingBalance: number;
  netReceivable: number;
  overdueBalance: number;
  currentNotDue: number;
  days1To30: number;
  days31To60: number;
  days61To90: number;
  days90Plus: number;
  bucket0To30: number;
  bucket31To60: number;
  bucket61To90: number;
  bucket90Plus: number;
}

export interface InvoiceAgeing {
  invoiceId: number;
  invoiceNumber: string;
  customerId: number;
  customerName: string;
  customerType: string;
  invoiceDate: string;
  dueDate: string;
  grandTotal: number;
  paidAmount: number;
  creditNoteAmount: number;
  outstandingAmount: number;
  overdueDays: number;
  ageingBucket: string;
  currentNotDue: number;
  days1To30: number;
  days31To60: number;
  days61To90: number;
  days90Plus: number;
  status: string;
}

export interface ReportTable {
  reportKey: string;
  title: string;
  subtitle: string;
  columns: string[];
  rows: string[][];
  totals: Record<string, unknown>;
}

export interface DashboardSummary {
  todaysOrders: number;
  pendingOrders: number;
  totalSales: number;
  monthlySales: number;
  totalPurchases: number;
  monthlyPurchases: number;
  totalCollections: number;
  monthlyCollections: number;
  grossMargin: number;
  grossMarginPct: number;
  rawMaterialStockValue: number;
  finishedGoodsPackets: number;
  lowStockAlertCount: number;
  totalProductionRuns: number;
  yieldVarianceAlertCount: number;
  consumptionVarianceAlertCount: number;
  finalizedCostingCount: number;
  provisionalCostingCount: number;
  avgCostVariancePct: number;
  latestCostPerPacket: number;
  outstandingReceivables: number;
  overdueReceivables: number;
  unallocatedAdvances: number;
  varianceAlerts: {
    productionRunId: number;
    runNumber: string;
    productName: string;
    productionDate: string;
    alertType: string;
    itemName: string;
    variancePct: number;
    details: string;
  }[];
  recentTransactions: {
    type: string;
    referenceNumber: string;
    date: string;
    partyOrProduct: string;
    amountOrQty: number;
    status: string;
  }[];
  salesTrend: { date: string; sales: number }[];
  monthlySalesTrend: { month: string; sales: number; creditNotes: number; netSales: number }[];
  monthlyCollectionTrend: { month: string; collections: number }[];
  salesVsPurchases: { month: string; sales: number; purchases: number }[];
  productWiseSales: { productName: string; quantity: number; netSales: number }[];
  receivablesAgeing: { bucket: string; amount: number }[];
  plannedVsActualProduction: {
    runNumber: string;
    productName: string;
    plannedCost: number;
    actualCost: number;
    variancePct: number;
    expectedQty: number;
    actualGoodQty: number;
  }[];
  productionCostBreakdown: { category: string; amount: number }[];
  stockComposition: { type: string; value: number }[];
}

export interface AuditLogEntry {
  id: number;
  entityType: string;
  entityId: number;
  action: string;
  actorUsername: string;
  details: string;
  createdAt: string;
}
