package io.github.andr3w7911.hitokoma.ui.read

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.andr3w7911.hitokoma.data.komga.KomgaApi
import io.github.andr3w7911.hitokoma.reader.ReaderPage
import io.github.andr3w7911.hitokoma.ui.Loader

class ReaderViewModel(bookId: String, api: KomgaApi) : ViewModel() {
    private val loader = Loader(viewModelScope) {
        api.pages(bookId).map { ReaderPage(it.number, api.pageUrl(bookId, it)) }
    }
    val state = loader.state

    fun retry() = loader.load()
}
