# Planned Admin Studio journey

The initial acceptance path starts with secure Super Admin bootstrap. Create a Reading Tracker module, add text, date, integer and select fields, configure a form and list, preview with synthetic data, validate and publish under the approved policy. Invite two users. After a feature request is reviewed, create a draft from the published version, add an optional field and publish after validation.

The later Studio route map groups builders for modules, pages, forms, tables, navigation, dashboards, rules, workflows, validation, relationships and themes. Management routes cover users, roles, permissions, workspaces, feature flags, feedback, releases, history, audit, system health and settings. Document exact UI steps as screens ship.

## Manage custom roles

In Admin Studio, a Super Admin can open **Custom roles → Manage roles**. Enter a stable code beginning with `CUSTOM_`, a name, and a scope. Select the permissions, then choose **Create role**.

- For a global role, open **Accounts → View accounts** and grant it to another active user. Granting, revoking or changing the permissions of a global role ends the affected users’ sessions.
- For a shared workspace role, the workspace owner opens **Manage members** in the User portal and selects the role when adding or editing a member. Permission changes apply to existing scoped assignments on subsequent requests.

Select an existing custom role to change its name or permissions. The code and scope are fixed at creation. To delete a custom role, remove its assignments first. Built-in roles are available through the existing account and workspace controls. [Custom roles API](../api/API_GUIDE.md#custom-roles)

## Solo release approval

For a solo installation, the operator can explicitly enable `LIFEOS_ALLOW_SOLO_RELEASE_APPROVAL=true` in the application environment. The publishing Super Admin can then choose **Approve → Save review** for their own draft and select **Apply release**. When a designated publisher is configured, only that account can approve its own contribution. Solo approvals are marked in release history and the audit log. The setting defaults to false.
