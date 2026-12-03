(function () {
  'use strict';

  const container = document.getElementById('pet-cards-container');
  const addButton = document.getElementById('add-pet-button');
  const filterBar = document.getElementById('pet-filters');
  if (!container || !addButton || !filterBar || !window.PawCareAuth) return;

  const speciesUrl = '/api/catalog/species';
  const animalsUrl = '/api/animals';
  const speciesNames = new Map();
  const breedNames = new Map();
  let animals = [];
  let activeFilter = 'all';
  let catalogPromise;

  function escapeHtml(value) {
    return String(value == null ? '' : value).replace(/[&<>"']/g, function (character) {
      return ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[character];
    });
  }

  async function readJson(response) {
    let body = null;
    try { body = await response.json(); } catch (_) { /* Use a safe generic message below. */ }
    if (!response.ok) {
      throw new Error(body && (body.message || body.error) || 'The request could not be completed.');
    }
    return body;
  }

  function request(url, options) {
    return window.PawCareAuth.request(url, options).then(readJson);
  }

  function categoryFor(speciesCode) {
    const code = String(speciesCode || '').toUpperCase();
    return code === 'DOG' ? 'dog' : code === 'CAT' ? 'cat' : 'other';
  }

  function displayName(code, names) {
    return names.get(code) || String(code || '').replace(/_/g, ' ');
  }

  function updateFilterCounts() {
    const counts = {
      all: animals.length,
      dog: animals.filter(function (animal) { return categoryFor(animal.speciesCode) === 'dog'; }).length,
      cat: animals.filter(function (animal) { return categoryFor(animal.speciesCode) === 'cat'; }).length
    };
    filterBar.querySelectorAll('.filter-btn').forEach(function (button) {
      const filter = button.dataset.filter;
      const count = button.querySelector('[data-pet-count]');
      if (count && Object.prototype.hasOwnProperty.call(counts, filter)) count.textContent = counts[filter];
    });
  }

  function render() {
    updateFilterCounts();
    const visible = animals.filter(function (animal) {
      return activeFilter === 'all' || categoryFor(animal.speciesCode) === activeFilter;
    });
    if (visible.length === 0) {
      const message = animals.length === 0
        ? 'No pet profiles yet. Add your first pet to get started.'
        : 'No pets match this filter.';
      container.innerHTML = '<div class="bg-surface-container-lowest rounded-lg p-space-lg shadow-sm text-center">' +
        '<p class="font-body-md text-body-md text-on-surface-variant">' + message + '</p>' +
        (animals.length === 0 ? '<button type="button" data-empty-add class="mt-4 bg-primary-container text-on-primary font-label-lg py-2.5 px-space-lg rounded-full">Add a pet</button>' : '') +
        '</div>';
      return;
    }

    container.replaceChildren();
    visible.forEach(function (animal) {
      const card = document.createElement('article');
      card.className = 'pet-card bg-surface-container-lowest rounded-lg p-space-lg shadow-sm flex flex-col gap-space-md';
      card.dataset.category = categoryFor(animal.speciesCode);
      const species = displayName(animal.speciesCode, speciesNames);
      const breed = displayName(animal.breedCode, breedNames);
      const details = [animal.birthDate, animal.sex === 'UNKNOWN' ? 'Sex unspecified' : animal.sex]
        .filter(Boolean).join(' • ');
      const weight = animal.weightKg == null ? 'Not recorded' : animal.weightKg + ' kg';
      card.innerHTML = '<div class="flex items-start justify-between gap-space-md">' +
        '<div class="flex items-center gap-space-md min-w-0">' +
        petAvatar(animal) +
        '<div class="min-w-0"><h2 class="font-headline-sm text-headline-sm text-on-surface truncate">' + escapeHtml(animal.name) + '</h2>' +
        '<p class="font-body-sm text-body-sm text-on-surface-variant truncate">' + escapeHtml(species) + ' • ' + escapeHtml(breed) + '</p></div></div>' +
        '<span class="px-space-sm py-1 rounded-full bg-surface-container-low text-primary font-label-sm">' + (animal.active ? 'Active' : 'Inactive') + '</span></div>' +
        '<div class="flex flex-wrap gap-1.5"><span class="bg-surface-container-low text-on-surface-variant px-2.5 py-1 rounded-full font-label-sm">' + escapeHtml(details || 'No birth date recorded') + '</span>' +
        '<span class="bg-surface-container-low text-on-surface-variant px-2.5 py-1 rounded-full font-label-sm">' + escapeHtml(weight) + '</span></div>' +
        '<div class="flex items-center justify-between gap-2 flex-wrap"><span class="font-body-sm text-on-surface-variant">Pet ID ' + escapeHtml(animal.id) + '</span>' +
        '<div class="flex gap-2"><a href="../health_medical_records/?animalId=' + encodeURIComponent(animal.id) + '" class="bg-surface-container-low hover:bg-surface-container text-primary font-label-md py-2 px-space-md rounded-full">Health</a>' +
        '<button type="button" data-edit-animal="' + escapeHtml(animal.id) + '" class="bg-surface-container-low hover:bg-surface-container text-on-surface-variant font-label-md py-2 px-space-md rounded-full">Edit</button></div></div>';
      container.appendChild(card);
    });
    hydratePhotos(container);
  }

  function petAvatar(animal) {
    if (!animal.photoPath) {
      return '<div class="w-16 h-16 rounded-full bg-surface-container-low text-primary flex items-center justify-center shrink-0"><span translate="no" class="material-symbols-outlined text-[30px]">pets</span></div>';
    }
    return '<img data-animal-photo="' + escapeHtml(animal.id) + '" alt="" class="w-16 h-16 rounded-full object-cover bg-surface-container-low shrink-0">';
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
        const url = URL.createObjectURL(blob);
        img.src = url;
      }).catch(function () { /* The profile remains usable when the photo cannot be loaded. */ });
    });
  }

  async function loadAnimals() {
    container.innerHTML = '<p class="font-body-md text-body-md text-on-surface-variant" role="status">Loading your pets…</p>';
    try {
      const result = await request(animalsUrl, { method: 'GET', headers: { Accept: 'application/json' } });
      if (!Array.isArray(result)) throw new Error('The animal list response was invalid.');
      animals = result;
      render();
    } catch (error) {
      container.innerHTML = '<div class="bg-surface-container-lowest rounded-lg p-space-lg shadow-sm" role="alert">' +
        '<p class="font-body-md text-on-surface">' + escapeHtml(error.message || 'Your pets could not be loaded.') + '</p>' +
        '<button type="button" data-retry-animals class="mt-3 bg-primary-container text-on-primary font-label-lg py-2 px-space-md rounded-full">Try again</button></div>';
    }
  }

  async function loadSpecies() {
    if (!catalogPromise) {
      catalogPromise = request(speciesUrl, { method: 'GET', headers: { Accept: 'application/json' } }).then(function (list) {
        if (!Array.isArray(list)) throw new Error('The species catalog response was invalid.');
        list.forEach(function (item) {
          if (item && item.code && item.name) speciesNames.set(item.code, item.name);
        });
        return list;
      }).catch(function (error) {
        catalogPromise = null;
        throw error;
      });
    }
    return catalogPromise;
  }

  async function loadBreeds(speciesCode, select, selectedCode) {
    select.innerHTML = '<option value="">Loading breeds…</option>';
    select.disabled = true;
    try {
      const breeds = await request(speciesUrl + '/' + encodeURIComponent(speciesCode) + '/breeds', {
        method: 'GET', headers: { Accept: 'application/json' }
      });
      if (!Array.isArray(breeds)) throw new Error('The breed catalog response was invalid.');
      breeds.forEach(function (breed) { if (breed && breed.code && breed.name) breedNames.set(breed.code, breed.name); });
      select.replaceChildren(new Option('Select a breed', ''));
      breeds.forEach(function (breed) {
        const option = new Option(breed.name, breed.code);
        option.selected = breed.code === selectedCode;
        select.appendChild(option);
      });
      select.disabled = breeds.length === 0;
      if (breeds.length === 0) select.replaceChildren(new Option('No breeds available', ''));
    } catch (error) {
      select.replaceChildren(new Option('Could not load breeds', ''));
      select.disabled = true;
      throw error;
    }
  }

  function closeDialog(dialog) {
    dialog.remove();
  }

  async function openEditor(animal) {
    const dialog = document.createElement('div');
    dialog.className = 'fixed inset-0 z-[100] bg-on-surface/40 flex items-center justify-center p-4';
    dialog.innerHTML = '<section role="dialog" aria-modal="true" aria-labelledby="pet-editor-title" class="w-full max-w-lg max-h-[90vh] overflow-y-auto bg-surface rounded-lg p-space-lg shadow-xl">' +
      '<div class="flex items-center justify-between gap-3 mb-space-md"><h2 id="pet-editor-title" class="font-headline-sm text-on-surface">' + (animal ? 'Edit pet profile' : 'Add a pet') + '</h2>' +
      '<button type="button" data-close-editor aria-label="Close" class="w-10 h-10 rounded-full hover:bg-surface-container">×</button></div>' +
      '<p data-form-message class="hidden mb-space-sm font-body-sm" role="alert"></p>' +
      '<form class="flex flex-col gap-space-sm" data-pet-form>' +
      '<label class="font-label-md">Pet name<input name="name" maxlength="80" required class="mt-1 w-full rounded-lg border border-outline-variant bg-surface-container-lowest p-3" value="' + escapeHtml(animal && animal.name) + '"></label>' +
      '<label class="font-label-md">Species<select name="speciesCode" required class="mt-1 w-full rounded-lg border border-outline-variant bg-surface-container-lowest p-3"><option value="">Loading species…</option></select></label>' +
      '<label class="font-label-md">Breed<select name="breedCode" required disabled class="mt-1 w-full rounded-lg border border-outline-variant bg-surface-container-lowest p-3"><option value="">Choose a species first</option></select></label>' +
      '<label class="font-label-md">Birth date (optional)<input name="birthDate" type="date" class="mt-1 w-full rounded-lg border border-outline-variant bg-surface-container-lowest p-3" value="' + escapeHtml(animal && animal.birthDate) + '"></label>' +
      '<label class="font-label-md">Sex<select name="sex" required class="mt-1 w-full rounded-lg border border-outline-variant bg-surface-container-lowest p-3"><option value="">Select</option><option value="MALE">Male</option><option value="FEMALE">Female</option><option value="UNKNOWN">Unknown</option></select></label>' +
      '<label class="font-label-md">Weight in kg (optional)<input name="weightKg" type="number" min="0.01" max="9999.99" step="0.01" class="mt-1 w-full rounded-lg border border-outline-variant bg-surface-container-lowest p-3" value="' + escapeHtml(animal && animal.weightKg) + '"></label>' +
      '<label class="font-label-md md:col-span-2">Photo (JPEG or PNG, optional, 5 MB max)<input name="photo" type="file" accept="image/jpeg,image/png" class="mt-1 w-full rounded-lg border border-outline-variant bg-surface-container-lowest p-3"></label>' +
      '<div class="flex justify-end gap-2 pt-2"><button type="button" data-close-editor class="px-4 py-2 rounded-full bg-surface-container text-on-surface">Cancel</button><button type="submit" class="px-5 py-2 rounded-full bg-primary-container text-on-primary">Save pet</button></div></form></section>';
    document.body.appendChild(dialog);
    const form = dialog.querySelector('[data-pet-form]');
    const speciesSelect = form.elements.speciesCode;
    const breedSelect = form.elements.breedCode;
    const sexSelect = form.elements.sex;
    if (animal && animal.sex) sexSelect.value = animal.sex;
    dialog.addEventListener('click', function (event) {
      if (event.target === dialog || event.target.closest('[data-close-editor]')) closeDialog(dialog);
    });
    dialog.addEventListener('keydown', function (event) {
      if (event.key === 'Escape') closeDialog(dialog);
    });
    try {
      const species = await loadSpecies();
      speciesSelect.replaceChildren(new Option('Select a species', ''));
      species.forEach(function (item) {
        const option = new Option(item.name, item.code);
        option.selected = animal && item.code === animal.speciesCode;
        speciesSelect.appendChild(option);
      });
      if (animal && animal.speciesCode) await loadBreeds(animal.speciesCode, breedSelect, animal.breedCode);
      speciesSelect.addEventListener('change', function () {
        if (!speciesSelect.value) {
          breedSelect.replaceChildren(new Option('Choose a species first', ''));
          breedSelect.disabled = true;
          return;
        }
        loadBreeds(speciesSelect.value, breedSelect).catch(function (error) {
          showFormMessage(dialog, error.message, true);
        });
      });
    } catch (error) {
      showFormMessage(dialog, 'Catalog unavailable: ' + (error.message || 'please try again.'), true);
    }
    form.addEventListener('submit', async function (event) {
      event.preventDefault();
      if (!form.reportValidity()) return;
      const submit = form.querySelector('[type="submit"]');
      submit.disabled = true;
      submit.textContent = 'Saving…';
      const weightValue = form.elements.weightKg.value;
      const payload = {
        name: form.elements.name.value.trim(),
        speciesCode: speciesSelect.value,
        breedCode: breedSelect.value,
        birthDate: form.elements.birthDate.value || null,
        sex: sexSelect.value,
        weightKg: weightValue ? Number(weightValue) : null
      };
      try {
        const saved = await request(animal ? animalsUrl + '/' + encodeURIComponent(animal.id) : animalsUrl, {
          method: animal ? 'PUT' : 'POST',
          headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
          body: JSON.stringify(payload)
        });
        let photoError = '';
        const photo = form.elements.photo.files[0];
        if (photo && (!/^image\/(jpeg|png)$/.test(photo.type) || photo.size > 5 * 1024 * 1024)) {
          photoError = 'The pet was saved, but the photo must be a JPEG or PNG of 5 MB or less.';
        } else if (photo) {
          try {
            const data = new FormData();
            data.append('photo', photo);
            await request(animalsUrl + '/' + encodeURIComponent(saved.id) + '/photo', {
              method: 'POST',
              headers: { Accept: 'application/json' },
              body: data
            });
          } catch (error) {
            photoError = error.message || 'The pet was saved, but the photo could not be uploaded.';
          }
        }
        closeDialog(dialog);
        await loadAnimals();
        if (photoError) {
          container.insertAdjacentHTML('afterbegin', '<p class="font-body-sm text-error" role="alert">' + escapeHtml(photoError) + '</p>');
        }
      } catch (error) {
        showFormMessage(dialog, error.message || 'The pet could not be saved.', true);
        submit.disabled = false;
        submit.textContent = 'Save pet';
      }
    });
  }

  function showFormMessage(dialog, message, isError) {
    const box = dialog.querySelector('[data-form-message]');
    box.textContent = message;
    box.classList.remove('hidden', 'text-error', 'text-primary');
    box.classList.add(isError ? 'text-error' : 'text-primary');
  }

  addButton.addEventListener('click', function () { openEditor(null); });
  filterBar.addEventListener('click', function (event) {
    const button = event.target.closest('.filter-btn');
    if (!button) return;
    activeFilter = button.dataset.filter || 'all';
    filterBar.querySelectorAll('.filter-btn').forEach(function (item) {
      item.classList.remove('bg-primary', 'text-on-primary');
      item.classList.add('bg-surface-container-lowest', 'text-on-surface-variant');
    });
    button.classList.remove('bg-surface-container-lowest', 'text-on-surface-variant');
    button.classList.add('bg-primary', 'text-on-primary');
    render();
  });
  container.addEventListener('click', function (event) {
    if (event.target.closest('[data-retry-animals]')) loadAnimals();
    if (event.target.closest('[data-empty-add]')) openEditor(null);
    const edit = event.target.closest('[data-edit-animal]');
    if (edit) {
      const animal = animals.find(function (item) { return String(item.id) === edit.dataset.editAnimal; });
      if (animal) openEditor(animal);
    }
  });

  loadAnimals();
})();
