(function () {
  'use strict';

  const greeting = document.getElementById('ownerGreeting');
  const summary = document.getElementById('ownerSummary');
  const petsPanel = document.getElementById('ownerPetCards');
  if (!greeting || !summary || !petsPanel || !window.PawCareAuth) return;

  function escapeHtml(value) {
    return String(value == null ? '' : value).replace(/[&<>"']/g, function (character) {
      return ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[character];
    });
  }

  async function readJson(response) {
    let body = null;
    try { body = await response.json(); } catch (_) { /* Keep the generic message below. */ }
    if (!response.ok) {
      throw new Error(body && (body.message || body.error) || 'The request could not be completed.');
    }
    return body;
  }

  function request(url, options) {
    return window.PawCareAuth.request(url, options).then(readJson);
  }

  function initials(user) {
    const letters = [user.firstName, user.lastName]
      .filter(Boolean)
      .map(function (part) { return part.trim().charAt(0).toUpperCase(); })
      .join('');
    return letters || '•';
  }

  function greetingFor(name) {
    const hour = new Date().getHours();
    const part = hour < 12 ? 'Good morning' : hour < 18 ? 'Good afternoon' : 'Good evening';
    return part + ', ' + name + '!';
  }

  function summaryFor(animals) {
    const names = animals.map(function (animal) { return animal.name; }).filter(Boolean);
    if (names.length === 0) return 'Your account has no pets yet. Add one when you are ready.';
    if (names.length === 1) return 'Here is how ' + names[0] + ' is doing today.';
    if (names.length === 2) return 'Here is how ' + names[0] + ' and ' + names[1] + ' are doing today.';
    return 'Here is how your ' + names.length + ' pets are doing today.';
  }

  function ageLabel(birthDate) {
    if (!birthDate) return '';
    const born = new Date(birthDate + 'T00:00:00');
    if (Number.isNaN(born.getTime())) return '';
    const now = new Date();
    let months = (now.getFullYear() - born.getFullYear()) * 12 + (now.getMonth() - born.getMonth());
    if (now.getDate() < born.getDate()) months -= 1;
    if (months < 0) return '';
    if (months < 12) return months + (months === 1 ? ' mo' : ' mos');
    const years = Math.floor(months / 12);
    return years + (years === 1 ? ' yr' : ' yrs');
  }

  function formatDate(value) {
    if (!value) return '';
    const date = new Date(value.length === 10 ? value + 'T00:00:00' : value);
    if (Number.isNaN(date.getTime())) return value;
    return new Intl.DateTimeFormat(undefined, { month: 'short', day: 'numeric' }).format(date);
  }

  function renderPets(animals, speciesNames) {
    if (!animals.length) {
      petsPanel.innerHTML = '<div class="bg-surface-container-lowest w-full rounded-lg p-space-md shadow-sm">' +
        '<p class="font-body-md text-on-surface-variant">No pets on this account yet.</p>' +
        '<a class="inline-flex mt-3 bg-primary text-on-primary font-label-lg py-2 px-space-md rounded-full" href="../my_pets_pet_profiles/">Add a pet</a></div>';
      return;
    }
    petsPanel.innerHTML = animals.map(function (animal) {
      const species = speciesNames.get(animal.speciesCode) || String(animal.speciesCode || '').replace(/_/g, ' ');
      const age = ageLabel(animal.birthDate);
      const subtitle = [species, age].filter(Boolean).join(' • ');
      const weight = animal.weightKg == null ? 'Not recorded' : animal.weightKg + ' kg';
      return '<article class="bg-surface-container-lowest w-[280px] flex-shrink-0 rounded-lg p-space-md shadow-sm flex flex-col justify-between space-y-space-md">' +
        '<div class="flex items-start gap-space-md">' + petAvatar(animal) +
        '<div class="flex flex-col min-w-0"><h3 class="font-title-lg text-title-lg text-on-surface font-bold truncate">' + escapeHtml(animal.name) + '</h3>' +
        '<span class="font-body-sm text-body-sm text-on-surface-variant truncate">' + escapeHtml(subtitle || 'Pet') + '</span></div></div>' +
        '<div class="bg-surface-container-low p-space-sm rounded-DEFAULT flex items-center justify-between">' +
        '<div class="flex flex-col"><span class="font-label-sm text-label-sm text-on-surface-variant">Weight</span>' +
        '<span class="font-label-lg text-label-lg font-bold">' + escapeHtml(weight) + '</span></div>' +
        '<div class="flex flex-col"><span class="font-label-sm text-label-sm text-on-surface-variant">Status</span>' +
        '<span class="font-label-lg text-label-lg font-bold text-primary">' + (animal.active ? 'Active' : 'Inactive') + '</span></div></div>' +
        '<a class="w-full bg-surface-container-high text-primary font-label-lg text-label-lg py-2 rounded-full font-bold flex items-center justify-center gap-1" href="../health_medical_records/?animalId=' + encodeURIComponent(animal.id) + '">' +
        '<span>View Health Card</span><span translate="no" class="material-symbols-outlined text-[16px]">arrow_forward</span></a></article>';
    }).join('');
    hydratePhotos(petsPanel);
  }

  function petAvatar(animal) {
    if (!animal.photoPath) {
      return '<div class="w-16 h-16 rounded-full bg-primary-fixed text-primary flex items-center justify-center flex-shrink-0">' +
        '<span translate="no" class="material-symbols-outlined text-[30px]">pets</span></div>';
    }
    return '<img data-animal-photo="' + escapeHtml(animal.id) + '" alt="" class="w-16 h-16 rounded-full object-cover bg-primary-fixed flex-shrink-0">';
  }

  function hydratePhotos(root) {
    root.querySelectorAll('[data-animal-photo]').forEach(function (img) {
      window.PawCareAuth.request('/api/animals/' + encodeURIComponent(img.dataset.animalPhoto) + '/photo', {
        headers: { Accept: 'image/jpeg, image/png' }
      }).then(function (response) {
        if (!response.ok) return null;
        return response.blob();
      }).then(function (blob) {
        if (!blob) return;
        img.src = URL.createObjectURL(blob);
      }).catch(function () { /* Keep the profile card even when the photo request fails. */ });
    });
  }

  function renderActivity(items) {
    const panel = document.getElementById('ownerActivity');
    if (!panel) return;
    if (!items.length) {
      panel.innerHTML = '<p class="font-body-md text-on-surface-variant">No care activity yet.</p>';
      return;
    }
    panel.innerHTML = items.slice(0, 6).map(function (item) {
      return '<div class="flex items-start gap-space-sm"><div class="w-10 h-10 rounded-full bg-primary-fixed flex items-center justify-center text-primary flex-shrink-0">' +
        '<span translate="no" class="material-symbols-outlined text-[20px]">' + item.icon + '</span></div>' +
        '<div class="flex flex-col flex-1 min-w-0"><div class="flex items-center justify-between gap-space-sm">' +
        '<span class="font-label-lg text-label-lg font-bold text-on-surface">' + escapeHtml(item.title) + '</span>' +
        '<span class="font-label-sm text-label-sm text-on-surface-variant">' + escapeHtml(item.when) + '</span></div>' +
        '<p class="font-body-sm text-body-sm text-on-surface-variant mt-0.5">' + escapeHtml(item.detail) + '</p></div></div>';
    }).join('');
  }

  async function loadActivity(animals) {
    const items = [];
    await Promise.all(animals.slice(0, 8).map(async function (animal) {
      try {
        const vaccinations = await request('/api/animals/' + encodeURIComponent(animal.id) + '/vaccinations', {
          headers: { Accept: 'application/json' }
        });
        if (Array.isArray(vaccinations)) {
          vaccinations.forEach(function (row) {
            items.push({
              when: row.administeredDate || '',
              title: row.vaccineName || 'Vaccination',
              detail: 'Recorded for ' + animal.name,
              icon: 'vaccines'
            });
          });
        }
      } catch (_) { /* An animal with no medical record has no vaccinations yet. */ }
      try {
        const treatments = await request('/api/animals/' + encodeURIComponent(animal.id) + '/treatments', {
          headers: { Accept: 'application/json' }
        });
        if (Array.isArray(treatments)) {
          treatments.forEach(function (row) {
            items.push({
              when: row.treatmentDate || '',
              title: row.diagnosis || row.medication || 'Treatment',
              detail: 'Recorded for ' + animal.name,
              icon: 'medication'
            });
          });
        }
      } catch (_) { /* Same as vaccinations: missing records are an empty history. */ }
    }));
    items.sort(function (left, right) { return String(right.when).localeCompare(String(left.when)); });
    items.forEach(function (item) { item.when = formatDate(item.when); });
    renderActivity(items);
  }

  async function load() {
    const user = await request('/api/auth/me', { headers: { Accept: 'application/json' } });
    const name = (user.firstName || '').trim() || 'there';
    greeting.textContent = greetingFor(name);
    const mark = initials(user);
    const avatar = document.getElementById('ownerAvatar');
    const portrait = document.getElementById('ownerPortrait');
    if (avatar) avatar.textContent = mark;
    if (portrait) portrait.textContent = mark;

    const results = await Promise.all([
      request('/api/animals', { headers: { Accept: 'application/json' } }),
      request('/api/adoptions/requests/mine', { headers: { Accept: 'application/json' } }).catch(function () { return []; }),
      request('/api/catalog/species', { headers: { Accept: 'application/json' } }).catch(function () { return []; })
    ]);
    const animals = Array.isArray(results[0]) ? results[0] : [];
    const requests = Array.isArray(results[1]) ? results[1] : [];
    const speciesNames = new Map((Array.isArray(results[2]) ? results[2] : []).map(function (item) {
      return [item.code, item.name || item.code];
    }));
    const activePets = animals.filter(function (animal) { return animal.active !== false; }).length;
    const pendingAdoptions = requests.filter(function (row) { return row.status === 'PENDING'; }).length;
    document.getElementById('kpiPets').textContent = String(activePets);
    document.getElementById('kpiAdoptions').textContent = String(pendingAdoptions);
    summary.textContent = summaryFor(animals);
    renderPets(animals, speciesNames);
    await loadActivity(animals);

    const appointmentsPanel = document.getElementById('ownerAppointments');
    const visitCount = document.getElementById('kpiVisits');
    if (visitCount && appointmentsPanel) {
      const updateVisits = function () {
        const articles = appointmentsPanel.querySelectorAll('[data-appointment-id]');
        let upcoming = 0;
        articles.forEach(function (article) {
          const status = (article.querySelector('span.rounded-full') || {}).textContent || '';
          if (status.trim() === 'PENDING' || status.trim() === 'ACCEPTED') upcoming += 1;
        });
        visitCount.textContent = String(upcoming);
      };
      updateVisits();
      new MutationObserver(updateVisits).observe(appointmentsPanel, { childList: true, subtree: true });
    }
  }

  document.addEventListener('DOMContentLoaded', function () {
    load().catch(function (error) {
      summary.textContent = error.message || 'Your overview could not be loaded.';
      petsPanel.innerHTML = '<p class="font-body-md text-error" role="alert">' + escapeHtml(summary.textContent) + '</p>';
    });
  });
})();
