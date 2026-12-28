package io.github.andr3w7911.hitokoma.data.komga

/** What a long list is sorted by. With a date, the newest come first. */
enum class ListOrder { Title, Added, Updated, Released }

/** What a long list shows. Something that wasn't started is [Unfinished] too. */
enum class ListFilter { Everything, Unfinished, Reading }

/** How the user wants to see a long list. */
data class ListChoice(val order: ListOrder = ListOrder.Title, val filter: ListFilter = ListFilter.Everything)
