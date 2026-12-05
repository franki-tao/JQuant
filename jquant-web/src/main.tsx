import React from 'react';
import ReactDOM from 'react-dom/client';
import { BrowserRouter, Route, Routes } from 'react-router-dom';
import App from './App';
import { WorkbenchHome } from './components/WorkbenchHome';
import { NAV_GROUPS } from './nav/groups';
import { NotFoundRoute, ROUTE_ELEMENTS } from './routes';
import './styles.css';

ReactDOM.createRoot(document.getElementById('root')!).render(
  <React.StrictMode>
    <BrowserRouter basename="/">
      <Routes>
        <Route element={<App />}>
          <Route index element={<WorkbenchHome />} />
          {NAV_GROUPS.flatMap((group) =>
            group.items.map((item) => (
              <Route
                key={item.tab}
                path={item.path.slice(1)}
                element={ROUTE_ELEMENTS[item.tab]}
              />
            ))
          )}
          <Route path="*" element={<NotFoundRoute />} />
        </Route>
      </Routes>
    </BrowserRouter>
  </React.StrictMode>
);
