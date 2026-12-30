import type { Revision, SendRequest, SettingName } from '@sbb-polarion/react-sbb-polarion';

/** Content of the `appearance` setting, as the backend's AppearanceSettingsModel serializes it. */
export interface AppearanceContent {
  pageBreakPaperSize: boolean;
}

/** The single setting name the generic framework uses when a feature has no named configurations. */
export const DEFAULT_NAME = 'Default';

const SETTINGS_URL = '/settings/appearance';
const DEFAULT_URL = `${SETTINGS_URL}/names/${DEFAULT_NAME}`;

/** The calls of the Appearance page, over the settings endpoints of the generic extension. */
export function createAppearanceService(sendRequest: SendRequest) {
  const request = async (method: string, url: string, content?: AppearanceContent): Promise<Response> => {
    const response = await sendRequest({
      method,
      url,
      ...(content && { contentType: 'application/json', body: JSON.stringify(content) }),
    });
    if (!response.ok) {
      const error = (await response.json().catch(() => ({}))) as { message?: string };
      throw new Error(error.message || `HTTP ${response.status}`);
    }
    return response;
  };
  const read = async <T>(url: string): Promise<T> => (await request('GET', url)).json() as Promise<T>;
  const inScope = (url: string, scope: string) => `${url}?scope=${encodeURIComponent(scope)}`;

  return {
    /**
     * Whether the scope stores a setting of its own. The names of a project include the setting it inherits,
     * and each name tells the scope it was found in.
     */
    hasOwnContent: async (scope: string): Promise<boolean> => {
      const names = await read<SettingName[]>(inScope(`${SETTINGS_URL}/names`, scope));
      return names.some((name) => name.name === DEFAULT_NAME && name.scope === scope);
    },
    /** For a project without a setting of its own this is the content it inherits from the repository. */
    loadContent: (scope: string, revision?: string) =>
      read<AppearanceContent>(
        inScope(`${DEFAULT_URL}/content`, scope) + (revision ? `&revision=${encodeURIComponent(revision)}` : ''),
      ),
    loadDefaultContent: () => read<AppearanceContent>(`${SETTINGS_URL}/default-content`),
    loadRevisions: (_name: string, scope: string) => read<Revision[]>(inScope(`${DEFAULT_URL}/revisions`, scope)),
    saveContent: async (scope: string, content: AppearanceContent): Promise<void> => {
      await request('PUT', inScope(`${DEFAULT_URL}/content`, scope), content);
    },
    /** A project without a setting of its own inherits the one of the repository. */
    deleteContent: async (scope: string): Promise<void> => {
      await request('DELETE', inScope(DEFAULT_URL, scope));
    },
  };
}
