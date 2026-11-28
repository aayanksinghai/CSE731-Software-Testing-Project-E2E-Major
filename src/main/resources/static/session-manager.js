/**
 * TicketHub Session & Inactivity Management
 * Automatically logs out inactive accounts after a configurable timeout period.
 * Tracks user activity (mouse, keyboard, scroll, touch) and enforces session security.
 */
(function() {
  // Default inactivity timeout: 15 minutes (900,000 ms)
  // Can be overridden in console or tests via sessionStorage.setItem('tbs_custom_timeout_ms', '15000')
  const DEFAULT_TIMEOUT_MS = 15 * 60 * 1000; 

  function getTimeoutMs() {
    const custom = sessionStorage.getItem('tbs_custom_timeout_ms');
    if (custom && !isNaN(parseInt(custom))) {
      return parseInt(custom);
    }
    return DEFAULT_TIMEOUT_MS;
  }

  function isLoggedIn() {
    return !!localStorage.getItem('token');
  }

  function recordActivity() {
    if (!isLoggedIn()) return;
    const now = Date.now();
    const last = parseInt(localStorage.getItem('tbs_last_active') || '0', 10);
    // Throttle writes to localStorage to once every 2 seconds
    if (now - last > 2000) {
      localStorage.setItem('tbs_last_active', now.toString());
    }
  }

  function logoutDueToTimeout(reason = 'inactivity') {
    localStorage.removeItem('token');
    localStorage.removeItem('user');
    localStorage.removeItem('tbs_last_active');
    
    // If not already on login page, redirect
    const path = window.location.pathname;
    if (!path.endsWith('login.html')) {
      const redirectTarget = encodeURIComponent(window.location.pathname.split('/').pop() + window.location.search);
      window.location.href = `login.html?timeout=${reason}&redirect=${redirectTarget}`;
    }
  }

  function checkInactivity() {
    if (!isLoggedIn()) return;
    const lastActive = parseInt(localStorage.getItem('tbs_last_active') || '0', 10);
    if (!lastActive) {
      // First activity record for this login session
      recordActivity();
      return;
    }
    const elapsed = Date.now() - lastActive;
    if (elapsed > getTimeoutMs()) {
      console.warn(`[SessionManager] Inactive for ${Math.round(elapsed / 1000)}s. Logging out.`);
      logoutDueToTimeout('inactivity');
    }
  }

  // Intercept fetch calls: If backend returns 401 Unauthorized, automatically handle session expiry
  const originalFetch = window.fetch;
  window.fetch = async function(...args) {
    const response = await originalFetch.apply(this, args);
    if (response.status === 401 && isLoggedIn()) {
      console.warn('[SessionManager] Received 401 Unauthorized from API. Session expired.');
      logoutDueToTimeout('expired');
    }
    return response;
  };

  // Register user activity listeners
  const activityEvents = ['mousemove', 'mousedown', 'keydown', 'touchstart', 'scroll', 'click'];
  activityEvents.forEach(evt => {
    window.addEventListener(evt, recordActivity, { passive: true });
  });

  // Check on load immediately
  checkInactivity();

  // Run periodic inactivity checks every 5 seconds
  setInterval(checkInactivity, 5000);

  // Expose to window for manual testing and logout
  window.TicketHubSession = {
    recordActivity,
    logoutDueToTimeout,
    getRemainingSeconds: function() {
      if (!isLoggedIn()) return 0;
      const last = parseInt(localStorage.getItem('tbs_last_active') || Date.now().toString(), 10);
      const remaining = getTimeoutMs() - (Date.now() - last);
      return Math.max(0, Math.round(remaining / 1000));
    },
    setTimeoutMinutes: function(mins) {
      sessionStorage.setItem('tbs_custom_timeout_ms', (mins * 60 * 1000).toString());
    }
  };
})();
