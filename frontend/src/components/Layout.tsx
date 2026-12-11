import { useEffect, useState } from 'react';
import { Link, NavLink, Outlet, useLocation, useNavigate } from 'react-router-dom';
import { useAuth } from '../state/auth';
import { useOrderUpdates } from '../state/orderUpdates';
import { useCart } from '../state/cart';
import { countLabel, formatMoney } from '../lib/format';
import { useToast } from './toast';
import { errorText } from '../api/client';

interface NavItem {
  to: string;
  label: string;
  end?: boolean;
}

export function Layout() {
  const { user, logout } = useAuth();
  const { unreadCount } = useOrderUpdates();
  const unreadLabel = unreadCount > 99 ? '99+' : String(unreadCount);
  const { cart, enabled: cartEnabled, portions } = useCart();
  const [open, setOpen] = useState(false);
  const location = useLocation();
  const navigate = useNavigate();
  const toast = useToast();

  useEffect(() => setOpen(false), [user?.id, user?.role]);

  const client = user?.role === 'CLIENT' ? user : null;
  let nav: NavItem[] = [{ to: '/', label: 'Каталог', end: true }];
  if (client) {
    const profileName = [client.firstName, client.lastName].filter(Boolean).join(' ');
    nav = [
      ...nav,
      { to: '/account', label: profileName || client.email, end: true },
      { to: '/orders', label: 'Мои заказы' },
      { to: '/notifications', label: 'Уведомления' },
      { to: '/preferences', label: 'Предпочтения' },
      { to: '/kitchen/apply', label: 'Открыть свою кухню' },
    ];
  } else if (user?.role === 'KITCHEN') {
    nav = [
      { to: '/kitchen', label: 'Заказы', end: true },
      { to: '/kitchen/menu', label: 'Меню и остатки' },
      { to: '/notifications', label: 'Уведомления' },
      { to: '/kitchen/reviews', label: 'Отзывы' },
      { to: '/kitchen/profile', label: 'Профиль кухни' },
      { to: '/', label: 'Каталог', end: true },
    ];
  } else if (user?.role === 'ADMIN') {
    nav = [
      { to: '/admin', label: 'Кухни', end: true },
      { to: '/admin/reviews', label: 'Отзывы' },
      { to: '/', label: 'Каталог', end: true },
    ];
  }

  const onLogout = async () => {
    try {
      await logout();
      navigate('/');
    } catch (error) {
      toast(errorText(error), 'danger');
    }
  };

  const navigation = (
    <nav className="nav" id="main-nav" aria-label="Основное меню">
      {nav.map((item) => (
        <NavLink key={item.to} to={item.to} end={item.end}>
          {item.label}
          {item.to === '/notifications' && unreadCount > 0 && <span className="badge">{unreadLabel}</span>}
        </NavLink>
      ))}
      {user && !client && (
        <button type="button" className="btn ghost sm mobile-logout" onClick={onLogout} style={{ justifyContent: 'flex-start' }}>
          Выйти ({user.email})
        </button>
      )}
    </nav>
  );

  const menuToggle = (
    <button
      type="button"
      className="btn sm menu-toggle"
      aria-expanded={open}
      aria-controls="main-nav"
      onClick={() => setOpen((value) => !value)}
    >
      {open ? 'Закрыть' : 'Меню'}
      {!open && unreadCount > 0 && <span className="badge menu-unread" aria-label={'Непрочитанные уведомления: ' + unreadLabel}>{unreadLabel}</span>}
    </button>
  );

  return (
    <>
      <a className="skip-link" href="#main">Перейти к содержимому</a>
      <header className={`topbar${client ? ' client-topbar' : ''}${open ? ' open' : ''}`}>
        <Link to={user?.role === 'KITCHEN' ? '/kitchen' : user?.role === 'ADMIN' ? '/admin' : '/'} className="logo" aria-label="FoodFlow — на главную">
          <i aria-hidden="true">F</i>FoodFlow
        </Link>
        {!client && navigation}
        <div className="right">
          {cartEnabled && (
            <NavLink to="/cart" className={({ isActive }) => `cart-btn${isActive ? ' active' : ''}`} aria-label={`Корзина: ${countLabel(portions, ['порция', 'порции', 'порций'])}`}>
              Корзина{cart.items.length > 0 && <span className="desk-total"> · {formatMoney(cart.totalPrice)}</span>}
              {portions > 0 && <span className="badge">{portions}</span>}
            </NavLink>
          )}
          {client ? (
            <>
              {menuToggle}
              <NavLink className="btn sm account-link" to="/account" end>
                Кабинет
              </NavLink>
            </>
          ) : (
            <>
              {user ? (
                <div className="user">
                  <div className="avatar" aria-hidden="true">{user.email.charAt(0)}</div>
                  <span className="email">{user.email}</span>
                  <button type="button" className="btn sm" onClick={onLogout}>Выйти</button>
                </div>
              ) : (
                <>
                  <Link className="btn sm" to="/login" state={{ from: location.pathname + location.search }}>Войти</Link>
                  <Link className="btn primary sm" to="/register">Регистрация</Link>
                </>
              )}
              {menuToggle}
            </>
          )}
        </div>
        {client && navigation}
      </header>
      <main className="page" id="main" tabIndex={-1}>
        <Outlet />
      </main>
      <footer className="site-footer">
        FoodFlow
      </footer>
    </>
  );
}
