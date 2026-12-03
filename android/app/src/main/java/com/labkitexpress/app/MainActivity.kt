package com.labkitexpress.app

import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private lateinit var backend: SupabaseClient
    private val worker = Executors.newSingleThreadExecutor()
    private val navy = Color.rgb(19, 35, 61)
    private val blue = Color.rgb(33, 111, 237)
    private val pale = Color.rgb(242, 247, 253)
    private val ink = Color.rgb(30, 43, 63)
    private val muted = Color.rgb(108, 124, 145)
    private var screen = "home"
    private var previousAuth = "home"
    private var selected: EquipmentItem? = null
    private var selectedRequestQuantity = 1
    private var inventory: List<EquipmentItem> = emptyList()
    private var rentals: List<RentalItem> = emptyList()
    private var searchText = ""
    private var selectedCategory = "All equipment"
    private var adminTab = "requests"
    private var confirmationEmail = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        backend = SupabaseClient(this)
        window.statusBarColor = Color.WHITE
        window.navigationBarColor = Color.WHITE
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        if (intent?.data != null) handleAuthLink(intent.data!!)
        render()
        loadEquipment()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.data?.let { handleAuthLink(it) }
    }

    private fun handleAuthLink(uri: Uri) {
        val values = Uri.parse("https://callback.invalid/?${uri.fragment.orEmpty()}")
        val access = values.getQueryParameter("access_token") ?: uri.getQueryParameter("access_token") ?: return
        val refresh = values.getQueryParameter("refresh_token") ?: uri.getQueryParameter("refresh_token")
        val type = values.getQueryParameter("type") ?: uri.getQueryParameter("type")
        backend.setRecoverySession(access, refresh)
        if (type == "recovery") screen = "reset" else screen = "dashboard"
        render()
        if (type != "recovery") runTask({ backend.loadProfile() }, { render() }, false)
    }

    private fun loadEquipment() = runTask({ backend.equipment() }, { inventory = it; render() })

    private fun <T> runTask(block: () -> T, success: (T) -> Unit, showErrorToast: Boolean = true) {
        worker.execute {
            try {
                val result = block()
                runOnUiThread { success(result) }
            } catch (error: Exception) {
                runOnUiThread {
                    if (showErrorToast) toast(friendlyError(error))
                }
            }
        }
    }

    private fun render() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(249, 251, 254))
        }
        page.addView(header(), LinearLayout.LayoutParams(-1, wrap(64)))
        val scroll = ScrollView(this).apply { isFillViewport = true; clipToPadding = false }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(28))
        }
        when (screen) {
            "home" -> home(body)
            "catalogue" -> catalogue(body)
            "detail" -> detail(body)
            "login" -> authForm(body, false)
            "signup" -> authForm(body, true)
            "forgot" -> forgotForm(body)
            "reset" -> resetForm(body)
            "request" -> requestForm(body)
            "dashboard" -> dashboard(body)
            "admin" -> admin(body)
            "how" -> howItWorks(body)
        }
        scroll.addView(body)
        page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        page.addView(bottomNav(), LinearLayout.LayoutParams(-1, wrap(64)))
        setContentView(page)
    }

    private fun header(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), 0, dp(18), 0)
            setBackgroundColor(Color.WHITE)
        }
        val mark = label("⌘", 24f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            background = rounded(blue, 14)
        }
        bar.addView(mark, LinearLayout.LayoutParams(dp(38), dp(38)))
        val brand = label("  LabKit Express", 18f, navy, true)
        bar.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        val accountLabel = if (backend.isSignedIn) backend.fullName.ifBlank { "Account" }.substringBefore(' ') else "Sign in"
        val account = label(accountLabel, 14f, blue, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setOnClickListener { screen = if (backend.isSignedIn) "dashboard" else "login"; render() }
        }
        bar.addView(account)
        return bar
    }

    private fun bottomNav(): View {
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.WHITE)
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        val options = listOf("⌂" to "Home", "⌕" to "Explore", "▤" to "Requests", "◉" to "Account")
        options.forEach { (icon, label) ->
            val active = when (label) { "Home" -> screen == "home"; "Explore" -> screen == "catalogue" || screen == "detail"; "Requests" -> screen == "dashboard" || screen == "admin"; else -> screen == "login" || screen == "signup" }
            val button = label("$icon\n$label", 11f, if (active) blue else muted, active).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(4), 0, dp(2))
                setOnClickListener {
                    screen = when (label) {
                        "Home" -> "home"
                        "Explore" -> "catalogue"
                        "Requests" -> if (!backend.isSignedIn) "login" else if (backend.role == "admin") "admin" else "dashboard"
                        else -> if (backend.isSignedIn) "dashboard" else "login"
                    }
                    render()
                    if (screen == "dashboard") refreshRentals()
                    if (screen == "admin") refreshAdmin()
                }
            }
            nav.addView(button, LinearLayout.LayoutParams(0, -1, 1f))
        }
        return nav
    }

    private fun home(body: LinearLayout) {
        val hero = card(navy, 24)
        val content = vertical(0)
        content.addView(label("CAMPUS HARDWARE, REIMAGINED", 11f, Color.rgb(155, 195, 255), true))
        content.addView(space(14))
        content.addView(label("Build the thing you’ve been thinking about.", 30f, Color.WHITE, true))
        content.addView(space(12))
        content.addView(label("Borrow the tools, boards and components you need — right from your campus.", 15f, Color.rgb(218, 229, 245)))
        content.addView(space(20))
        content.addView(actionButton("Explore equipment", true) { screen = "catalogue"; render() })
        content.addView(space(8))
        content.addView(actionButton("How it works", false) { screen = "how"; render() })
        hero.addView(content)
        body.addView(hero, marginBottom(18))
        body.addView(label("A BETTER WAY TO BUILD", 11f, blue, true))
        body.addView(label("Less time sourcing. More time making.", 23f, navy, true), marginTop(6))
        body.addView(label("Discover campus equipment, request what you need, and keep your project moving.", 14f, muted), marginTop(8))
        body.addView(space(20))
        body.addView(label("Browse the toolkit", 20f, navy, true))
        body.addView(label("Development boards · Sensors · Robotics · Measuring tools", 13f, muted), marginTop(6))
        body.addView(space(12))
        if (inventory.isEmpty()) body.addView(label("Loading equipment…", 14f, muted))
        else inventory.take(4).forEach { item -> equipmentCard(body, item) }
        body.addView(actionButton("View all equipment", false) { screen = "catalogue"; render() }, marginTop(8))
        body.addView(space(22))
        body.addView(label("How renting works", 20f, navy, true))
        listOf("01  Explore the catalogue", "02  Request dates and quantity", "03  Collect after staff approval", "04  Return it for the next maker").forEach { line -> body.addView(infoCard(line, "A simple campus-led process."), marginTop(9)) }
        body.addView(space(16))
        body.addView(actionButton("Create a student account", true) { screen = "signup"; render() })
    }

    private fun catalogue(body: LinearLayout) {
        title(body, "Find the right hardware", "Search campus equipment and check availability.")
        val search = field("Search boards, sensors, kits…").apply {
            setText(searchText)
            addTextChangedListener(SimpleWatcher { searchText = it; refreshCatalogueResults() })
        }
        body.addView(search, marginBottom(12))
        val categoryNames = listOf("All equipment") + inventory.map { it.category }.filter { it.isNotBlank() }.distinct().sorted()
        val category = android.widget.Spinner(this)
        category.adapter = android.widget.ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, categoryNames)
        category.setSelection(categoryNames.indexOf(selectedCategory).coerceAtLeast(0))
        category.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                selectedCategory = categoryNames.getOrElse(position) { "All equipment" }
                refreshCatalogueResults()
            }
        }
        body.addView(category, marginBottom(12))
        val results = vertical(0).apply { tag = "catalogue_results" }
        body.addView(results)
        fillCatalogue(results)
    }

    private fun refreshCatalogueResults() {
        val results = findViewById<View>(android.R.id.content)?.let { findTag(it, "catalogue_results") as? LinearLayout } ?: return
        fillCatalogue(results)
    }

    private fun findTag(view: View, target: String): View? {
        if (view.tag == target) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) findTag(view.getChildAt(i), target)?.let { return it }
        return null
    }

    private fun fillCatalogue(results: LinearLayout) {
        results.removeAllViews()
        val found = inventory.filter { item ->
            (item.name + " " + item.shortDescription).contains(searchText, true) &&
                (selectedCategory == "All equipment" || item.category == selectedCategory)
        }
        results.addView(label("${found.size} equipment listing${if (found.size == 1) "" else "s"}", 13f, muted, true), marginBottom(10))
        if (found.isEmpty()) results.addView(infoCard("No matching equipment", "Try another search or category."))
        else found.forEach { equipmentCard(results, it) }
    }

    private fun equipmentCard(parent: LinearLayout, item: EquipmentItem) {
        val box = card(Color.WHITE, 17)
        val inner = vertical(0)
        inner.addView(label(item.category.ifBlank { "CAMPUS HARDWARE" }.uppercase(), 10f, blue, true))
        inner.addView(label(item.name, 19f, navy, true), marginTop(7))
        inner.addView(label(item.shortDescription.ifBlank { item.description }, 13f, muted), marginTop(6))
        val avail = label("${item.available} available     ${money(item.fee)} / day", 13f, ink, true).apply { setPadding(0, dp(12), 0, 0) }
        inner.addView(avail)
        inner.addView(actionButton("View details", false) { selected = item; screen = "detail"; render() }, marginTop(10))
        box.addView(inner)
        parent.addView(box, marginBottom(12))
    }

    private fun detail(body: LinearLayout) {
        val item = selected ?: inventory.firstOrNull()
        if (item == null) { title(body, "Equipment", "Loading listing…"); return }
        body.addView(label("${item.category.ifBlank { "CAMPUS HARDWARE" }}  /  EQUIPMENT", 11f, blue, true))
        body.addView(label(item.name, 29f, navy, true), marginTop(8))
        body.addView(label(item.description.ifBlank { item.shortDescription }, 15f, muted), marginTop(10))
        body.addView(infoCard("${item.available} units available", "${money(item.fee)} per day${if (item.deposit > 0) " · ${money(item.deposit)} refundable deposit" else ""}"), marginTop(18))
        body.addView(space(16))
        body.addView(label("Specifications", 18f, navy, true))
        body.addView(label(item.specifications.ifBlank { "Specifications not provided." }, 14f, muted), marginTop(8))
        if (item.accessories.isNotBlank()) body.addView(infoCard("Included in the kit", item.accessories), marginTop(12))
        if (item.handling.isNotBlank()) body.addView(infoCard("Handle with care", item.handling), marginTop(10))
        body.addView(space(16))
        val qty = field("1").apply { inputType = InputType.TYPE_CLASS_NUMBER; setText("1") }
        body.addView(label("Quantity", 14f, ink, true))
        body.addView(qty, marginTop(6))
        body.addView(actionButton(if (item.available > 0) "Request this equipment" else "Currently unavailable", true) {
            if (item.available < 1) toast("This listing is currently unavailable")
            else {
                val quantity = qty.text.toString().toIntOrNull()?.coerceAtLeast(1) ?: 1
                selected = item
                selectedRequestQuantity = quantity
                if (backend.isSignedIn) { screen = "request"; render() }
                else { previousAuth = "request"; screen = "login"; render() }
            }
        }, marginTop(12))
        body.addView(label("Requests are reviewed by your campus lab team. No online payment.", 12f, muted), marginTop(8))
    }

    private fun authForm(body: LinearLayout, signup: Boolean) {
        title(body, if (signup) "Create your account" else "Welcome back", if (signup) "Join the campus maker community." else "Sign in to manage your equipment requests.")
        val name = if (signup) field("Full name") else null
        val student = if (signup) field("Student ID") else null
        val department = if (signup) field("Department") else null
        val email = field("Campus email").apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            if (!signup) setText(confirmationEmail)
        }
        val password = field("Password").apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
        if (name != null) body.addView(name, marginBottom(10))
        if (student != null) body.addView(student, marginBottom(10))
        if (department != null) body.addView(department, marginBottom(10))
        body.addView(email, marginBottom(10))
        body.addView(password, marginBottom(8))
        if (!signup) {
            body.addView(textButton("Forgot password?", blue) { screen = "forgot"; render() }, marginBottom(4))
            body.addView(textButton("Resend confirmation email", blue) {
                val mail = email.text.toString().trim()
                if (!android.util.Patterns.EMAIL_ADDRESS.matcher(mail).matches()) { toast("Enter your email first"); return@textButton }
                runTask({ backend.resendSignupConfirmation(mail) }, { toast("If the account is awaiting confirmation, a new email has been sent.") })
            }, marginBottom(12))
        }
        body.addView(actionButton(if (signup) "Create account" else "Sign in", true) {
            val mail = email.text.toString().trim()
            val pass = password.text.toString()
            val fullName = name?.text?.toString()?.trim().orEmpty()
            val studentId = student?.text?.toString()?.trim().orEmpty()
            val course = department?.text?.toString()?.trim().orEmpty()
            if (!android.util.Patterns.EMAIL_ADDRESS.matcher(mail).matches()) { toast("Enter a valid campus email address"); return@actionButton }
            if (pass.length < 8) { toast("Password must have at least 8 characters"); return@actionButton }
            if (signup && (fullName.isBlank() || studentId.isBlank() || course.isBlank())) {
                toast("Enter your name, student ID, and department"); return@actionButton
            }
            runTask({
                if (signup) backend.signUp(fullName, studentId, course, mail, pass)
                else { backend.signIn(mail, pass); true }
            }, { active ->
                if (signup && !active) { confirmationEmail = mail; toast("Check your inbox and spam folder. Open the confirmation link on this phone, then sign in."); screen = "login"; render() }
                else { toast(if (signup) "Account created" else "Welcome back, ${backend.fullName.ifBlank { "maker" }}")
                    screen = if (previousAuth == "request" && selected != null) "request" else if (backend.role == "admin") "admin" else "dashboard"
                    render()
                }
            })
        }, marginTop(6))
        body.addView(textButton(if (signup) "Already registered? Sign in" else "New here? Create a student account", blue) {
            screen = if (signup) "login" else "signup"; render()
        }, marginTop(14))
        body.addView(space(16))
        body.addView(label("Sign-up always creates a student account. Lab staff access is assigned by an administrator.", 12f, muted))
    }

    private fun forgotForm(body: LinearLayout) {
        title(body, "Reset your password", "We’ll email you a secure reset link.")
        val email = field("Campus email").apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS }
        body.addView(email, marginBottom(12))
        body.addView(actionButton("Send reset link", true) {
            if (email.text.isNullOrBlank()) { toast("Enter your account email"); return@actionButton }
            runTask({ backend.sendPasswordReset(email.text.toString().trim()) }, { toast("If that account exists, a reset link is on its way."); screen = "login"; render() })
        })
        body.addView(textButton("Back to sign in", blue) { screen = "login"; render() }, marginTop(12))
    }

    private fun resetForm(body: LinearLayout) {
        title(body, "Choose a new password", "Use at least 8 characters.")
        val password = field("New password").apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
        body.addView(password, marginBottom(12))
        body.addView(actionButton("Update password", true) {
            if (password.text.length < 8) { toast("Password must be at least 8 characters"); return@actionButton }
            runTask({ backend.updatePassword(password.text.toString()) }, { screen = "dashboard"; toast("Password updated"); render() })
        })
    }

    private fun requestForm(body: LinearLayout) {
        val item = selected
        if (item == null) { screen = "catalogue"; render(); return }
        title(body, "Request equipment", "${item.name} · ${money(item.fee)} per day")
        val quantity = field("Quantity").apply { inputType = InputType.TYPE_CLASS_NUMBER; setText(selectedRequestQuantity.toString()) }
        val start = field("Start date · YYYY-MM-DD").apply { setText(today(0)) }
        val end = field("Return date · YYYY-MM-DD").apply { setText(today(7)) }
        start.setOnClickListener { pickDate(start) }; end.setOnClickListener { pickDate(end) }
        val purpose = field("Project or coursework purpose")
        val note = field("Note for the lab team (optional)", multiline = true)
        listOf(quantity, start, end, purpose, note).forEach { body.addView(it, marginBottom(10)) }
        body.addView(infoCard("No online payment", "Your campus lab team reviews the request and coordinates pickup."), marginBottom(12))
        body.addView(actionButton("Submit rental request", true) {
            val q = quantity.text.toString().toIntOrNull() ?: 0
            if (q < 1 || start.text.isNullOrBlank() || end.text.isNullOrBlank() || purpose.text.isNullOrBlank()) {
                toast("Enter a quantity, both dates, and a short purpose"); return@actionButton
            }
            runTask({ backend.createRequest(item.id, q, start.text.toString(), end.text.toString(), purpose.text.toString(), note.text.toString()) }, {
                toast("Request submitted for lab review"); screen = "dashboard"; refreshRentals()
            })
        })
    }

    private fun dashboard(body: LinearLayout) {
        if (!backend.isSignedIn) { screen = "login"; authForm(body, false); return }
        title(body, "Your requests", "Hello ${backend.fullName.ifBlank { "maker" }} — track your equipment rentals here.")
        body.addView(actionButton("Refresh", false) { refreshRentals() }, marginBottom(12))
        if (rentals.isEmpty()) body.addView(infoCard("No rental requests yet", "Browse equipment and send your first request."), marginBottom(12))
        rentals.forEach { rental ->
            val box = card(Color.WHITE, 16); val inner = vertical(0)
            inner.addView(label("${rental.number}   ·   ${rental.status}", 14f, blue, true))
            inner.addView(label(rental.equipment.ifBlank { "Equipment request" }, 17f, navy, true), marginTop(7))
            inner.addView(label("${rental.startDate} to ${rental.endDate}", 13f, muted), marginTop(5))
            if (rental.purpose.isNotBlank()) inner.addView(label("Purpose: ${rental.purpose}", 13f, muted), marginTop(5))
            if (rental.status == "Pending") inner.addView(actionButton("Cancel request", false) {
                AlertDialog.Builder(this).setTitle("Cancel request?").setMessage("Only pending requests can be cancelled.")
                    .setNegativeButton("Keep", null).setPositiveButton("Cancel request") { _, _ ->
                        runTask({ backend.cancelRequest(rental.id) }, { toast("Request cancelled"); refreshRentals() })
                    }.show()
            }, marginTop(10))
            box.addView(inner); body.addView(box, marginBottom(12))
        }
        if (backend.role == "admin") body.addView(actionButton("Open lab operations", true) { screen = "admin"; refreshAdmin() }, marginTop(8))
        body.addView(actionButton("Sign out", false) { backend.signOut(); rentals = emptyList(); screen = "home"; render() }, marginTop(16))
    }

    private fun refreshRentals() = runTask({ backend.myRentals() }, { rentals = it; render() })
    private fun refreshAdmin() = runTask({
        val requestRows = backend.adminRentals()
        val equipmentRows = backend.equipment()
        requestRows to equipmentRows
    }, { (requestRows, equipmentRows) -> rentals = requestRows; inventory = equipmentRows; render() })

    private fun admin(body: LinearLayout) {
        if (!backend.isSignedIn || backend.role != "admin") {
            title(body, "Lab operations", "Administrator access is required.")
            body.addView(actionButton("Back to my account", false) { screen = "dashboard"; render() }); return
        }
        title(body, "Lab operations", "Review requests and manage shared equipment.")
        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tabs.addView(actionButton("Rental requests", adminTab == "requests") { adminTab = "requests"; render() }, LinearLayout.LayoutParams(0, wrap(48), 1f))
        tabs.addView(space(8), LinearLayout.LayoutParams(dp(8), 1))
        tabs.addView(actionButton("Equipment", adminTab == "equipment") { adminTab = "equipment"; render() }, LinearLayout.LayoutParams(0, wrap(48), 1f))
        body.addView(tabs, marginBottom(14))
        if (adminTab == "equipment") {
            body.addView(actionButton("Add equipment", true) { addEquipmentDialog() }, marginBottom(12))
            inventory.forEach { item -> body.addView(infoCard(item.name, "${item.category.ifBlank { "Hardware" }} · ${money(item.fee)}/day · ${item.total} units"), marginBottom(9)) }
        } else {
            if (rentals.isEmpty()) body.addView(infoCard("No requests", "New student requests appear here."))
            rentals.forEach { rental ->
                val box = card(Color.WHITE, 16); val inner = vertical(0)
                inner.addView(label("${rental.number}   ·   ${rental.status}", 14f, blue, true))
                inner.addView(label(rental.student.ifBlank { "Student" } + if (rental.studentCode.isBlank()) "" else " · ${rental.studentCode}", 15f, navy, true), marginTop(6))
                inner.addView(label(rental.equipment, 14f, ink), marginTop(5))
                inner.addView(label("${rental.startDate} to ${rental.endDate}", 13f, muted), marginTop(4))
                val actions = when (rental.status) {
                    "Pending" -> actionButton("Approve", true) { review(rental, true) }.also {
                        inner.addView(it, marginTop(10))
                        inner.addView(actionButton("Reject request", false) { review(rental, false) }, marginTop(7))
                    }
                    "Approved" -> actionButton("Issue equipment", true) { issueDialog(rental) }.also { inner.addView(it, marginTop(10)) }
                    "Active", "Overdue" -> actionButton("Record return", true) { returnDialog(rental) }.also { inner.addView(it, marginTop(10)) }
                    else -> null
                }
                actions
                box.addView(inner); body.addView(box, marginBottom(12))
            }
            body.addView(actionButton("Refresh requests", false) { refreshAdmin() }, marginTop(8))
        }
        body.addView(actionButton("Sign out", false) { backend.signOut(); screen = "home"; render() }, marginTop(16))
    }

    private fun review(rental: RentalItem, approve: Boolean) {
        AlertDialog.Builder(this).setTitle(if (approve) "Approve request?" else "Reject request?")
            .setMessage("${rental.number} · ${rental.equipment}")
            .setNegativeButton("Cancel", null).setPositiveButton(if (approve) "Approve" else "Reject") { _, _ ->
                runTask({ backend.reviewRequest(rental.id, approve) }, { toast(if (approve) "Request approved" else "Request rejected"); refreshAdmin() })
            }.show()
    }

    private fun issueDialog(rental: RentalItem) {
        val form = vertical(12)
        val due = EditText(this).apply { hint = "Due date and time (YYYY-MM-DDTHH:MM:SS+05:30)"; setText("${rental.endDate}T18:00:00+05:30") }
        val condition = EditText(this).apply { hint = "Handover condition"; setText("Good") }
        form.addView(due); form.addView(condition)
        AlertDialog.Builder(this).setTitle("Issue equipment").setView(form).setNegativeButton("Cancel", null)
            .setPositiveButton("Record issue") { _, _ -> runTask({ backend.issueRental(rental.id, due.text.toString(), condition.text.toString()) }, { toast("Equipment issued"); refreshAdmin() }) }.show()
    }

    private fun returnDialog(rental: RentalItem) {
        val form = vertical(12)
        val condition = EditText(this).apply { hint = "Return condition"; setText("Good") }
        val unavailable = EditText(this).apply { hint = "Damaged or missing units"; setText("0"); inputType = InputType.TYPE_CLASS_NUMBER }
        val notes = EditText(this).apply { hint = "Return notes (optional)" }
        form.addView(condition); form.addView(unavailable); form.addView(notes)
        AlertDialog.Builder(this).setTitle("Record equipment return").setView(form).setNegativeButton("Cancel", null)
            .setPositiveButton("Save return") { _, _ -> runTask({ backend.returnRental(rental.id, condition.text.toString(), notes.text.toString(), unavailable.text.toString().toIntOrNull() ?: 0) }, { toast("Return recorded"); refreshAdmin() }) }.show()
    }

    private fun addEquipmentDialog() {
        val form = vertical(10)
        val name = EditText(this).apply { hint = "Equipment name" }
        val fee = EditText(this).apply { hint = "Daily rental fee (₹)"; inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL }
        val count = EditText(this).apply { hint = "Total units"; inputType = InputType.TYPE_CLASS_NUMBER }
        form.addView(name); form.addView(fee); form.addView(count)
        AlertDialog.Builder(this).setTitle("Add equipment listing").setView(form).setNegativeButton("Cancel", null)
            .setPositiveButton("Add listing") { _, _ ->
                if (name.text.isNullOrBlank()) { toast("Enter an equipment name"); return@setPositiveButton }
                runTask({ backend.addEquipment(name.text.toString().trim(), fee.text.toString().toDoubleOrNull() ?: 0.0, count.text.toString().toIntOrNull() ?: 1) }, { toast("Equipment added"); refreshAdmin() })
            }.show()
    }

    private fun howItWorks(body: LinearLayout) {
        title(body, "From discovery to your workbench", "A clear campus-led process that gets equipment into your hands.")
        listOf("01 · Discover" to "Search the catalogue and check availability, specifications, and included accessories.",
            "02 · Request" to "Sign in, choose dates, and tell the lab team about your project.",
            "03 · Pick up" to "Your lab team reviews the request and confirms collection details. Bring your student ID.",
            "04 · Return" to "Bring equipment back by its due date, ready for the next student’s idea.").forEach { (heading, details) ->
            body.addView(infoCard(heading, details), marginTop(10))
        }
        body.addView(actionButton("Browse equipment", true) { screen = "catalogue"; render() }, marginTop(18))
    }

    private fun pickDate(target: EditText) {
        val calendar = Calendar.getInstance()
        DatePickerDialog(this, { _, year, month, day -> target.setText(String.format(Locale.US, "%04d-%02d-%02d", year, month + 1, day)) },
            calendar.get(Calendar.YEAR), calendar.get(Calendar.MONTH), calendar.get(Calendar.DAY_OF_MONTH)).show()
    }

    private fun today(offset: Int): String {
        val calendar = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, offset) }
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(calendar.time)
    }

    private fun title(body: LinearLayout, heading: String, subtitle: String) {
        body.addView(label(heading, 28f, navy, true))
        body.addView(label(subtitle, 14f, muted), marginTop(8))
        body.addView(space(18))
    }

    private fun infoCard(heading: String, details: String): View {
        val box = card(Color.WHITE, 15)
        val content = vertical(0)
        content.addView(label(heading, 15f, navy, true))
        content.addView(label(details, 13f, muted), marginTop(5))
        box.addView(content)
        return box
    }

    private fun card(color: Int, radius: Int): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(17), dp(17), dp(17), dp(17))
        background = rounded(color, radius, Color.rgb(231, 237, 246))
    }

    private fun vertical(padding: Int): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        if (padding > 0) setPadding(dp(padding), dp(padding), dp(padding), dp(padding))
    }

    private fun label(value: String, size: Float, color: Int, bold: Boolean = false): TextView = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setLineSpacing(dp(2).toFloat(), 1.05f)
    }

    private fun textButton(value: String, color: Int, action: () -> Unit) = label(value, 14f, color, true).apply {
        setPadding(0, dp(7), dp(6), dp(7)); setOnClickListener { action() }
    }

    private fun actionButton(value: String, primary: Boolean, action: () -> Unit): Button = Button(this).apply {
        text = value
        isAllCaps = false
        textSize = 14f
        setTextColor(if (primary) Color.WHITE else navy)
        background = rounded(if (primary) blue else Color.rgb(231, 239, 250), 14)
        minHeight = dp(48)
        setPadding(dp(12), dp(8), dp(12), dp(8))
        setOnClickListener { action() }
    }

    private fun field(hintText: String, multiline: Boolean = false): EditText = EditText(this).apply {
        hint = hintText
        textSize = 15f
        setTextColor(ink)
        setHintTextColor(muted)
        setPadding(dp(14), dp(12), dp(14), dp(12))
        background = rounded(Color.WHITE, 13, Color.rgb(219, 227, 238))
        if (multiline) { minLines = 3; gravity = Gravity.TOP or Gravity.START; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE }
        else imeOptions = EditorInfo.IME_ACTION_NEXT
    }

    private fun rounded(color: Int, radius: Int, stroke: Int? = null) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat(); if (stroke != null) setStroke(dp(1), stroke)
    }

    private fun space(height: Int): View = View(this).apply { layoutParams = LinearLayout.LayoutParams(1, dp(height)) }
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
    private fun wrap(value: Int): Int = dp(value)
    private fun marginBottom(value: Int) = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(value) }
    private fun marginTop(value: Int) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(value) }
    private fun money(value: Double): String = "₹" + NumberFormat.getNumberInstance(Locale("en", "IN")).format(value)
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    private fun friendlyError(error: Exception): String {
        val message = error.message.orEmpty()
        return when {
            message.contains("invalid_credentials", true) || message.contains("Invalid login credentials", true) ->
                "Email or password is incorrect. If you just signed up, confirm your email first or resend the confirmation link."
            message.contains("email_not_confirmed", true) || message.contains("Email not confirmed", true) ->
                "Confirm your email from the message we sent, then sign in. You can resend the link below."
            message.contains("already registered", true) || message.contains("already been registered", true) ->
                "An account with this email already exists. Sign in or reset your password."
            else -> message.ifBlank { "Something went wrong. Check your connection and try again." }
        }
    }

    private fun <T : View> T.withMargins(top: Int = 0, bottom: Int = 0): T {
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top); bottomMargin = dp(bottom) }
        return this
    }

    override fun onDestroy() {
        super.onDestroy()
        worker.shutdown()
    }
}

private class SimpleWatcher(private val changed: (String) -> Unit) : android.text.TextWatcher {
    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { changed(s?.toString().orEmpty()) }
    override fun afterTextChanged(s: android.text.Editable?) = Unit
}

