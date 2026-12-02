package dev.barrosw5.rise

import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.CreationExtras

// Gets our RiseApplication (and so the shared repository) inside a ViewModel factory
fun CreationExtras.riseApplication(): RiseApplication =
    this[APPLICATION_KEY] as RiseApplication
