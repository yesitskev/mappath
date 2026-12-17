package io.github.yesitskev.mappath

/**
 * Splits a path into its navigation steps, accepting both dot and bracket notation. A bracket may
 * carry an index (`[0]`) or a quoted property name (`['name']` / `["name"]`); the two styles may be
 * mixed freely, e.g. `$.store.book[0].title` and `$['store']['book'][0]` parse identically.
 */
internal fun parsePath(path: String): List<String> {
  val steps = mutableListOf<String>()
  val pending = StringBuilder()

  fun flush() {
    if (pending.isNotEmpty()) {
      steps.add(pending.toString())
      pending.clear()
    }
  }

  var i = if (path.startsWith("$")) 1 else 0
  while (i < path.length) {
    when (val c = path[i]) {
      '.' -> { flush(); i++ }
      '[' -> {
        flush()
        val close = path.indexOf(']', i)
        require(close != -1) { "Unclosed '[' in path: $path" }
        steps.add(path.substring(i + 1, close).trim().removeSurrounding("'").removeSurrounding("\""))
        i = close + 1
      }

      else -> { pending.append(c); i++ }
    }
  }
  flush()
  return steps
}

internal fun setMutating(root: MutableMap<String, Any>, path: String, value: Any): Any? {
  val steps = parsePath(path)
  require(steps.isNotEmpty()) { "Cannot set the root" }
  val parent = navigateToParent(root, steps, createIfMissing = false)
  return putOnContainer(parent, steps.last(), value)
}

internal fun addMutating(root: MutableMap<String, Any>, path: String, value: Any): Any? {
  val steps = parsePath(path)
  require(steps.isNotEmpty()) { "Cannot add at the root" }
  val parent = navigateToParent(root, steps, createIfMissing = true)
  return putOnContainer(parent, steps.last(), value)
}

internal fun deleteMutating(root: MutableMap<String, Any>, path: String): Any? {
  val steps = parsePath(path)
  require(steps.isNotEmpty()) { "Cannot delete the root" }
  val parent = navigateToParent(root, steps, createIfMissing = false)
  return removeFromContainer(parent, steps.last())
}

internal fun insertMutating(root: MutableMap<String, Any>, path: String, value: Any): Any? {
  val steps = parsePath(path)
  require(steps.isNotEmpty()) { "Cannot insert at the root" }
  val parent = navigateCreatingStructures(root, steps)
  return putOrExtend(parent, steps.last(), value)
}

/**
 * Walks every intermediate step, creating whatever container is missing along the way. A missing
 * child is a [MutableList] when the following step is a non-negative index, otherwise a
 * [MutableMap]. Lists may only be extended by appending at their next index.
 */
private fun navigateCreatingStructures(root: MutableMap<String, Any>, steps: List<String>): Any {
  var current: Any = root
  for (i in 0 until steps.size - 1) {
    val step = steps[i]
    val nextIsIndex = steps[i + 1].isIndex()
    current = when (current) {
      is Map<*, *> -> {
        @Suppress("UNCHECKED_CAST")
        val m = current as MutableMap<String, Any>
        m[step]?.also { requireContainer(it, step) } ?: newChild(nextIsIndex).also { m[step] = it }
      }

      is List<*> -> {
        @Suppress("UNCHECKED_CAST")
        val l = current as MutableList<Any>
        val idx = resolveInsertIndex(step, l.size)
        if (idx < l.size) l[idx].also { requireContainer(it, step) }
        else newChild(nextIsIndex).also { l.add(it) }
      }

      else -> throw IllegalArgumentException("Cannot navigate through non-map/non-list at: $step")
    }
  }
  return current
}

private fun putOrExtend(parent: Any, leaf: String, value: Any): Any? {
  return when (parent) {
    is Map<*, *> -> {
      @Suppress("UNCHECKED_CAST")
      (parent as MutableMap<String, Any>).put(leaf, value)
    }

    is List<*> -> {
      @Suppress("UNCHECKED_CAST")
      val l = parent as MutableList<Any>
      val idx = resolveInsertIndex(leaf, l.size)
      if (idx < l.size) l[idx].also { l[idx] = value }
      else null.also { l.add(value) }
    }

    else -> throw IllegalArgumentException("Cannot put on non-map/non-list container")
  }
}

private fun String.isIndex(): Boolean = (toIntOrNull() ?: -1) >= 0

private fun newChild(asList: Boolean): Any =
  if (asList) mutableListOf<Any>() else mutableMapOf<String, Any>()

private fun requireContainer(value: Any?, step: String) {
  require(value is Map<*, *> || value is List<*>) {
    "Cannot create structure through non-container value at: $step"
  }
}

/**
 * Resolves where [step] lands in a list of [size] elements. The first element added to a list always
 * goes at index `0`, regardless of the requested index; once the list is non-empty the requested
 * index is honoured as long as it points inside the list or at its append slot ([size]).
 */
private fun resolveInsertIndex(step: String, size: Int): Int {
  val requested = requireNotNull(step.toIntOrNull()) { "Invalid array index: $step" }
  require(requested >= 0) { "Invalid array index: $step" }
  if (size == 0) return 0
  require(requested <= size) {
    "Cannot insert at index $requested: list has size $size; insert only extends a list by appending at index $size"
  }
  return requested
}

private fun navigateToParent(root: Any?, steps: List<String>, createIfMissing: Boolean): Any {
  var current: Any? = root
  for (i in 0 until steps.size - 1) {
    val step = steps[i]
    current = when (val c = current) {
      is Map<*, *> -> {
        @Suppress("UNCHECKED_CAST")
        val m = c as MutableMap<String, Any>
        if (step in m) {
          m[step]
        } else {
          require(createIfMissing) { "Path does not exist: $step" }
          val fresh: MutableMap<String, Any> = mutableMapOf()
          m[step] = fresh
          fresh
        }
      }

      is List<*> -> {
        @Suppress("UNCHECKED_CAST")
        val l = c as MutableList<Any>
        val idx = requireNotNull(step.toIntOrNull()) { "Invalid array index: $step" }
        require(idx in l.indices) { "Path does not exist: $step" }
        l[idx]
      }

      else -> throw IllegalArgumentException("Cannot navigate through non-map/non-list at: $step")
    }
  }
  return requireNotNull(current) { "Path does not exist (parent is null)" }
}

private fun putOnContainer(parent: Any, leaf: String, value: Any): Any? {
  return when (parent) {
    is Map<*, *> -> {
      @Suppress("UNCHECKED_CAST")
      (parent as MutableMap<String, Any>).put(leaf, value)
    }

    is List<*> -> {
      @Suppress("UNCHECKED_CAST")
      val l = parent as MutableList<Any>
      val idx = requireNotNull(leaf.toIntOrNull()) { "Invalid array index: $leaf" }
      require(idx in l.indices) { "Index out of bounds: $leaf" }
      val previous = l[idx]
      l[idx] = value
      previous
    }

    else -> throw IllegalArgumentException("Cannot put on non-map/non-list container")
  }
}

private fun removeFromContainer(parent: Any, leaf: String): Any? {
  return when (parent) {
    is Map<*, *> -> {
      @Suppress("UNCHECKED_CAST")
      (parent as MutableMap<String, Any>).remove(leaf)
    }

    is List<*> -> {
      @Suppress("UNCHECKED_CAST")
      val l = parent as MutableList<Any>
      val idx = requireNotNull(leaf.toIntOrNull()) { "Invalid array index: $leaf" }
      require(idx in l.indices) { "Index out of bounds: $leaf" }
      l.removeAt(idx)
    }

    else -> throw IllegalArgumentException("Cannot remove from non-map/non-list container")
  }
}

internal fun getPropertyValue(item: Any?, property: String): Any? {
  var current: Any? = item

  for (part in property.split(".")) {
    current = when (current) {
      is Map<*, *> -> current[part]
      else -> null
    }

    if (current == null) break
  }

  return current
}
