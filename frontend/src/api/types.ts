// Типы повторяют DTO backend (пакет com.foodflow). UUID и даты приходят строками,
// BigDecimal — числом в рублях (docs/API.md).

export type UUID = string;
export type Instant = string;

export type UserRole = 'CLIENT' | 'KITCHEN' | 'ADMIN';

export interface User {
  id: UUID;
  email: string;
  role: UserRole;
  firstName: string | null;
  lastName: string | null;
  deliveryAddress: string | null;
  phone: string | null;
}

export interface NamedRef {
  id: UUID;
  name: string;
}

export interface CatalogDish {
  id: UUID;
  kitchenId: UUID;
  kitchenName: string;
  name: string;
  description: string;
  category: NamedRef;
  ingredients: NamedRef[];
  price: number;
  weightGrams: number;
  kcalPerPortion: number;
  availablePortions: number;
  available: boolean;
  photoUrl: string | null;
  averageRating: number | null;
  reviewCount: number;
  repeatOrderPercent: number | null;
  repeatOrderResponses: number;
}

export interface Page<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export type CatalogSort = 'priceAsc' | 'priceDesc' | 'relevance';

export interface CatalogQuery {
  kitchenId?: UUID;
  categoryId?: UUID;
  minPrice?: number;
  maxPrice?: number;
  availableOnly?: boolean;
  page?: number;
  size?: number;
  sort?: CatalogSort;
}

export interface RecommendationItem {
  dish: CatalogDish;
  score: number | null;
  explanation: string[];
}

export interface OrderHistoryRecommendation {
  dish: CatalogDish;
  score: number | null;
  reason: 'ORDERED_BEFORE' | 'SIMILAR_CATEGORY';
}

export interface RecommendationPage extends Page<RecommendationItem> {
  scoringEnabled: boolean;
  message: string | null;
}

export type Meal = 'BREAKFAST' | 'LUNCH' | 'DINNER';

export interface MealSlot {
  day: number;
  meal: Meal;
  item: RecommendationItem | null;
}

export interface MealPlan {
  budget: number;
  total: number;
  remaining: number;
  slots: MealSlot[];
}

export interface CartBatchItem {
  dishId: UUID;
  quantity: number;
  expectedUnitPrice: number;
}

export interface Compatibility {
  dishId: UUID;
  compatible: boolean;
  reason: string | null;
  excludedIngredientId: UUID | null;
}

export interface Preferences {
  userId: UUID;
  favoriteCategoryIds: UUID[];
  favoriteIngredientIds: UUID[];
  excludedIngredientIds: UUID[];
  kcalMin: number | null;
  kcalMax: number | null;
  updatedAt: Instant | null;
}

export interface PreferencesRequest {
  favoriteCategoryIds: UUID[];
  favoriteIngredientIds: UUID[];
  excludedIngredientIds: UUID[];
  kcalMin: number | null;
  kcalMax: number | null;
}

export interface CartItem {
  photoUrl: string | null;
  excludedIngredients: string[];
  dishId: UUID;
  dishName: string;
  quantity: number;
  priceAtAdd: number;
  currentPrice: number;
  lineTotal: number;
  priceChanged: boolean;
  availablePortions: number;
  available: boolean;
}

export interface Cart {
  id: UUID | null;
  kitchenId: UUID | null;
  items: CartItem[];
  totalPrice: number;
  hasPriceChanges: boolean;
  updatedAt: Instant | null;
}

export type OrderStatus = 'CREATED' | 'PREPARING' | 'DELIVERING' | 'COMPLETED' | 'CANCELLED';

export type PaymentMethod = 'CASH_ON_DELIVERY' | 'ONLINE_TEST';

export interface NotificationChannels {
  email: boolean;
  sms: boolean;
  push: boolean;
}

export type NotificationKind = 'NEW_ORDER' | 'ACCEPTED' | 'DELIVERING' | 'COMPLETED' | 'CUSTOMER_CANCELLED' | 'KITCHEN_CANCELLED';

export interface OrderNotification {
  id: UUID;
  orderId: UUID;
  kind: NotificationKind;
  refundedAmount: number | null;
  simulatedChannels: NotificationChannels;
  createdAt: string;
  readAt: string | null;
}

export interface NotificationFeed {
  items: OrderNotification[];
  hasNext: boolean;
}

export interface PaymentCardInput {
  lastFour: string;
  expiry: string;
}

export interface PaymentCard extends PaymentCardInput {
  id: UUID;
}

export interface OrderPayment {
  status: 'PAID' | 'REFUNDED';
  amount: number;
  cardLastFour: string | null;
  paidAt: Instant;
  refundedAmount: number;
  refundedAt: Instant | null;
  settlement: {
    commissionRate: number;
    commissionAmount: number;
    kitchenAmount: number;
  } | null;
}

export interface OrderItem {
  id: UUID;
  dishId: UUID;
  dishName: string;
  photoUrl: string | null;
  unitPrice: number;
  quantity: number;
  lineTotal: number;
  weightGrams: number;
  kcalPerPortion: number;
}

export interface OrderHistoryEntry {
  id: UUID;
  fromStatus: OrderStatus | null;
  toStatus: OrderStatus;
  actorId: UUID;
  reason: string | null;
  createdAt: Instant;
}

export interface DeliveryPoint {
  x: number;
  y: number;
}

export interface DemoDelivery {
  routeId: string;
  courierName: string;
  startedAt: Instant;
  durationSeconds: number;
  route: DeliveryPoint[];
}

export interface Order {
  id: UUID;
  orderNumber: string;
  customerId: UUID;
  kitchenId: UUID;
  deliveryAddress: string;
  phone: string;
  paymentMethod: PaymentMethod;
  payment: OrderPayment | null;
  delivery: DemoDelivery | null;
  comment: string | null;
  status: OrderStatus;
  version: number;
  totalPrice: number;
  cancellationReason: string | null;
  createdAt: Instant;
  updatedAt: Instant;
  items: OrderItem[];
  history: OrderHistoryEntry[];
}

export interface OrderCreateRequest {
  deliveryAddress: string;
  phone: string;
  comment: string | null;
  paymentMethod?: PaymentMethod;
  paymentCardId?: UUID;
  items: { dishId: UUID; quantity: number }[];
  acceptCurrentPrices: boolean;
  confirmedPriceFingerprint: string | null;
}

export interface PriceChangeItem {
  dishId: UUID;
  dishName: string;
  quantity: number;
  previousUnitPrice: number;
  currentUnitPrice: number;
  currentLineTotal: number;
}

export interface PriceChangedDetails {
  updatedTotal: number;
  updatedPriceFingerprint: string;
  items: PriceChangeItem[];
}

export interface Review {
  id: UUID;
  orderId: UUID;
  orderItemId: UUID;
  dishId: UUID;
  rating: number;
  reordered: boolean;
  text: string | null;
  visible: boolean;
  status: 'VISIBLE' | 'HIDDEN';
  moderationReason: string | null;
  moderatedBy: UUID | null;
  moderatedAt: Instant | null;
  verifiedAt: Instant | null;
  verifiedBy: UUID | null;
  createdAt: Instant;
}

export interface ReviewItemRequest {
  orderItemId: UUID;
  rating: number;
  reordered: boolean;
  text: string | null;
}

export type KitchenStatus = 'PENDING' | 'APPROVED' | 'REJECTED' | 'BLOCKED';

export interface Kitchen {
  id: UUID;
  name: string;
  description: string;
  contacts: string;
  deliveryArea: string;
  pickupAddress: string | null;
  status: KitchenStatus;
  acceptingOrders: boolean;
  createdAt: Instant;
  moderationReason: string | null;
  moderatedAt: Instant | null;
  verifiedAt: Instant | null;
  verifiedBy: UUID | null;
}

export interface KitchenApplication {
  name: string;
  description: string;
  contacts: string;
  deliveryArea: string;
  pickupAddress: string;
}

export interface KitchenApproval {
  kitchenDetailsVerified: boolean;
  contactsVerified: boolean;
  deliveryAreaVerified: boolean;
  legacyPickupAddress?: string;
}

export interface KitchenDish {
  id: UUID;
  kitchenId: UUID;
  name: string;
  description: string;
  category: NamedRef;
  ingredients: NamedRef[];
  price: number;
  weightGrams: number;
  kcalPerPortion: number;
  availablePortions: number;
  photoUrl: string | null;
  archived: boolean;
  createdAt: Instant;
}

export interface DishRequest {
  name: string;
  description: string;
  categoryId: UUID;
  ingredientIds: UUID[];
  price: number;
  weightGrams: number;
  kcalPerPortion: number;
  availablePortions: number;
  photoUrl: string | null;
}
